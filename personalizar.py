"""Personalização: guarda cores, efeito e imagens da pessoa, e entrega à tela.

A porta do programa muda a cada vez, então o navegador esqueceria tudo: por isso fica em arquivos."""
import json
import os
import re
from pathlib import Path

from starlette.concurrency import run_in_threadpool
from starlette.responses import FileResponse, JSONResponse, Response
from starlette.routing import Route

from versao import BASE

TEMA = BASE / "tema"
PADRAO = TEMA / "padrao"                # o visual de quem ainda não mudou nada
MEU = Path(os.environ.get("LOCALAPPDATA") or Path.home()) / "Melodix" / "visual"
AREAS = ("fundo", "entrada", "partitura", "resultado", "piano")
TIPOS = {"image/gif": b"GIF8", "image/webp": b"RIFF", "image/png": b"\x89PNG", "image/jpeg": b"\xff\xd8\xff"}
LIMITE = 20 * 1024 * 1024

CSS = (TEMA / "personalizar.css").read_text(encoding="utf-8")
# no <head> e não em css=: o Gradio reescreve o que recebe por ali e perde regras
HEAD = f"<style>{CSS}</style>" + "".join(f"<script>{(TEMA / n).read_text(encoding='utf-8')}</script>" for n in ("efeitos.js", "historico.js", "personalizar.js"))


def ler():
    for pasta in (MEU, PADRAO):
        try:
            dados = json.loads((pasta / "visual.json").read_text(encoding="utf-8"))
            if isinstance(dados, dict):
                return dados
        except (OSError, ValueError):
            pass
    return {}


def cor(nome, reserva):
    """Uma cor escolhida, para o que aparece antes de a tela carregar."""
    cores = ler().get("cores")
    valor = cores.get(nome) if isinstance(cores, dict) else None
    return valor if isinstance(valor, str) and re.fullmatch(r"#[0-9a-fA-F]{6}", valor) else reserva


def _gravar(nome, conteudo):
    """Troca o arquivo inteiro de uma vez: se faltar luz no meio, fica o anterior."""
    MEU.mkdir(parents=True, exist_ok=True)
    provisorio = MEU / (nome + ".novo")
    provisorio.write_bytes(conteudo)
    os.replace(provisorio, MEU / nome)


async def _corpo(pedido, limite):
    partes, total = [], 0
    async for parte in pedido.stream():
        total += len(parte)
        if total > limite:
            return None
        partes.append(parte)
    return b"".join(partes)


def _da_tela(pedido):
    """Só a própria tela manda este cabeçalho; um site aberto no navegador não consegue."""
    return pedido.headers.get("x-melodix") == "1"


async def _config(pedido):
    if pedido.method == "GET":
        return JSONResponse(await run_in_threadpool(ler), headers={"Cache-Control": "no-store"})
    if not _da_tela(pedido):
        return Response(status_code=403)
    try:
        if pedido.method == "DELETE":
            for arquivo in [MEU / "visual.json", *(MEU / a for a in AREAS)]:
                arquivo.unlink(missing_ok=True)
            return JSONResponse(ler())
        corpo = await _corpo(pedido, 20000)
        if corpo is None or not isinstance(json.loads(corpo), dict):
            return Response(status_code=400)
        await run_in_threadpool(_gravar, "visual.json", corpo)
    except ValueError:
        return Response(status_code=400)
    except OSError as e:
        return Response(str(e), status_code=507)
    return Response(status_code=204)


async def _imagem(pedido):
    area = pedido.path_params["area"]
    if area not in AREAS:
        return Response(status_code=404)
    if pedido.method == "GET":
        # no visual padrão, os olhos da entrada são os mesmos de todos os painéis
        arquivo = PADRAO / ("fundo" if area == "fundo" else "entrada") if pedido.query_params.get("o") == "padrao" else MEU / area
        try:
            with open(arquivo, "rb") as f:
                inicio = f.read(8)
        except OSError:
            return Response(status_code=404)
        tipo = next((t for t, marca in TIPOS.items() if inicio.startswith(marca)), None)
        if not tipo:
            return Response(status_code=404)
        return FileResponse(arquivo, media_type=tipo, headers={"Cache-Control": "max-age=31536000, immutable",
                                                               "X-Content-Type-Options": "nosniff"})
    if not _da_tela(pedido):
        return Response(status_code=403)
    try:
        if pedido.method == "DELETE":
            (MEU / area).unlink(missing_ok=True)
            return Response(status_code=204)
        corpo = await _corpo(pedido, LIMITE)
        if corpo is None:
            return Response(status_code=413)
        if not any(corpo.startswith(marca) for marca in TIPOS.values()):
            return Response(status_code=415)
        await run_in_threadpool(_gravar, area, corpo)
    except OSError as e:
        return Response(str(e), status_code=507)
    return Response(status_code=204)


ROTAS = [Route("/visual/config", _config, methods=["GET", "PUT", "DELETE"]),
         Route("/visual/imagem/{area}", _imagem, methods=["GET", "PUT", "DELETE"])]
