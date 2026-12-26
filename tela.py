"""A tela do Melodix e o que cada botão faz."""
import json
import os
import subprocess
import time
from html import escape
from pathlib import Path

import gradio as gr

import historico
import personalizar
import piano
import registro
import visual
from janela import encerrar
from scripts import previa
from scripts.instrumentos import NaoEhPiano
from scripts.pipeline import SAIDA, convert, convert_midi
from versao import BASE, VERSAO

JANELA = None                   # preenchida por servir()
# AutoHotkey portátil que vai junto na pasta do programa
AHK = BASE / "AutoHotkey" / "AutoHotkey64.exe"


def falha(mensagem, titulo=None):
    """Mostra o erro no painel. Não usa raise: o Gradio pararia ali e a tela ficaria em "Convertendo"."""
    return gr.update(value=None, interactive=False), visual.falhou(mensagem, titulo), None, *[gr.update(interactive=False)] * 2


def go(files, nome, keys, bpm, columns, armadura, progress=gr.Progress()):
    if not files:
        return falha("Adicione um print ou PDF da partitura.")
    registro.anotar(f"Conversão: {[(os.path.basename(f), os.path.getsize(f)) for f in files]} | nome={nome!r} | "
                    f"{keys} | BPM={bpm} | páginas={columns} | armadura={armadura}")

    return _rodar(lambda etapa: convert(files, 88 if keys.startswith("88") else 61, bpm if bpm and bpm > 0 else None,
                                        {"Automático": "auto"}.get(columns, columns), etapa,
                                        None if armadura == "Automática" else int(armadura), nome=nome),
                  progress, "Tente outro print com mais zoom.", files)


def go_midi(arquivo, nome, keys, bpm, progress=gr.Progress()):
    if not arquivo:
        return falha("Escolha um arquivo MIDI.")
    registro.anotar(f"MIDI: {(os.path.basename(arquivo), os.path.getsize(arquivo))} | nome={nome!r} | {keys} | BPM={bpm}")
    return _rodar(lambda etapa: convert_midi(arquivo, 88 if keys.startswith("88") else 61,
                                             bpm if bpm and bpm > 0 else None, etapa, nome=nome),
                  progress, "Tente outro arquivo.", [arquivo])


def _rodar(converter, progress, dica, origem):
    """Roda a conversão, anota cada etapa e devolve o que a tela mostra."""
    inicio = time.monotonic()

    def etapa(fracao, texto):
        registro.anotar(f"{fracao:.0%} {texto}")
        progress(fracao, desc=texto)

    try:
        out, i = converter(etapa)
    except NaoEhPiano as e:
        registro.anotar(f"Não é de piano: {e}")
        return falha(str(e), "Isso não é de piano")
    except Exception as e:
        registro.erro(f"FALHOU em {time.monotonic() - inicio:.0f}s")
        # RuntimeError traz mensagem escrita para o usuário; o resto é inesperado
        return falha(str(e) if isinstance(e, RuntimeError) else
                     f"Não consegui converter ({type(e).__name__}: {e}). {dica}")
    registro.anotar(f"Pronto em {time.monotonic() - inicio:.0f}s: {i}")
    try:
        historico.guardar(historico.identidade(origem), out)
    except OSError:
        registro.erro("Não guardei no histórico")
    return (gr.update(value=str(out), interactive=True), visual.resultado(Path(out).stem, i), str(out),
            *[gr.update(interactive=True)] * 2)


def do_historico(id_):
    """Uma música do Histórico ou do test drive volta para o painel Resultado, pronta para usar."""
    achada = historico.abrir(id_ or "")
    if not achada:
        return falha("Essa música não está mais no Histórico.", "Não achei a música")
    return _pronta(*achada, "Pronta. Clique em Ver no piano para ouvir aqui, ou em Abrir no AutoHotkey para tocar no jogo.")


def adicionar_ahk(arquivos):
    """Os .ahk que a pessoa já tem entram na lista, sem mexer nos arquivos dela."""
    entraram, ruins = historico.importar(arquivos or [])
    if entraram:
        gr.Info(f"{entraram} {'música adicionada' if entraram == 1 else 'músicas adicionadas'} ao Histórico.", title="Pronto")
    if ruins:
        gr.Warning("Não consegui ler: " + escape(", ".join(ruins[:5]) + (f" e mais {len(ruins) - 5}" if len(ruins) > 5 else "")) + ".", title="Atenção")
    return None


def ultima():
    """Ao abrir o programa, a última música convertida já está pronta."""
    try:
        achada = historico.ultima()
    except Exception:
        registro.erro("Última música não abriu")
        achada = None
    return _pronta(*achada, "Última música convertida") if achada else [gr.skip()] * 5


def _pronta(musica, caminho, texto):
    return (gr.update(value=caminho, interactive=True), visual.do_historico(musica, texto), caminho,
            *[gr.update(interactive=True)] * 2)


def tocar(caminho):
    """Abre o .ahk gerado no AutoHotkey que acompanha o programa (depois é só F1 no jogo)."""
    if not caminho or not os.path.isfile(caminho):
        raise gr.Error("Essa música não está mais aqui. Escolha outra no Histórico." if caminho else "Converta uma partitura primeiro.")
    if AHK.is_file():
        subprocess.Popen([str(AHK), caminho])
    elif hasattr(os, "startfile"):
        try:
            os.startfile(caminho)
        except OSError:
            raise gr.Error("AutoHotkey não encontrado. Instale o AutoHotkey v2.")
    else:
        raise gr.Error("AutoHotkey não encontrado.")
    gr.Info("Script aberto. Clique no piano do jogo e aperte F1 (F2 para).")


def ver_no_piano(caminho):
    """Prepara a prévia: as mesmas teclas e tempos que o .ahk manda para o jogo."""
    if not caminho or not os.path.isfile(caminho):
        raise gr.Error("Essa música não está mais aqui. Escolha outra no Histórico." if caminho else "Converta uma música primeiro.")
    try:
        notas = previa.ler(caminho)
    except Exception as e:
        registro.erro("Prévia no piano falhou")
        raise gr.Error(str(e) if isinstance(e, RuntimeError) else "Não consegui montar a prévia dessa música.")
    registro.anotar(f"Prévia no piano: {len(notas)} teclas")
    return f"<h2>{escape(Path(caminho).stem)}</h2>", json.dumps(notas, separators=(",", ":"))


def abrir_pasta():
    try:
        SAIDA.mkdir(exist_ok=True)
        os.startfile(SAIDA)
    except (OSError, AttributeError) as e:
        raise gr.Error(f"Não consegui abrir {SAIDA}: {e}")


def abrir_logs():
    try:
        os.startfile(registro.PASTA)
    except (OSError, AttributeError, TypeError) as e:
        raise gr.Error(f"Não consegui abrir os registros: {e}")
    gr.Info("Envie o arquivo mais recente desta pasta para quem te passou o Melodix.")


def adicionar(atuais, novos):
    """Acrescenta ao fim da fila, sem mexer na ordem do que já estava."""
    return [*(atuais or []), *(novos or [])]


def ordem(files):
    html = visual.fila([os.path.basename(f) for f in files or []])
    return gr.update(value=html, visible=bool(html))


with gr.Blocks(title="Melodix", analytics_enabled=False, fill_width=True, delete_cache=(3600, 86400)) as demo:
    gr.HTML(visual.topo(VERSAO), padding=False)
    with gr.Column(elem_id="tela-principal"):
        tipos = [".png", ".jpg", ".jpeg", ".pdf"]
        with gr.Row(equal_height=False):
            with gr.Column(scale=1, min_width=340, elem_classes="painel", elem_id="partitura"):
                gr.HTML("<h2>Partitura</h2>", padding=False)
                files = gr.File(label="Prints ou PDF, na ordem da música", file_count="multiple", file_types=tipos,
                                type="filepath", allow_reordering=True, height=190, elem_id="entrada")
                fila = gr.HTML(visible=False, padding=False)
                mais = gr.UploadButton("Adicionar mais páginas", file_count="multiple", file_types=tipos, type="filepath",
                                       size="sm")
                nome = gr.Textbox(label="Nome da música", placeholder="Vazio usa o nome do primeiro arquivo", max_lines=1)
                with gr.Accordion("Ajustes", open=False):
                    keys = gr.Radio(["61 teclas", "88 teclas"], value="61 teclas", label="Teclado do jogo")
                    bpm = gr.Number(label="BPM", info="Vazio segue a partitura (5% mais lento) ou o MIDI, com as mudanças", value=None,
                                    minimum=0, maximum=400)
                    columns = gr.Dropdown(["Automático", "1", "2", "3"], value="Automático", label="Páginas lado a lado")
                    armadura = gr.Dropdown([("Automática", "Automática")] +
                                           [(f"{abs(n)} {'♯' if n > 0 else '♭'}" if n else "Sem acidentes", str(n))
                                            for n in range(-7, 8)], value="Automática", label="Armadura")
                btn = gr.Button("Converter", variant="primary", elem_id="converter")
                midi = gr.UploadButton("Converter um arquivo MIDI", file_count="single", file_types=[".mid", ".midi"],
                                       type="filepath", elem_id="midi")
            with gr.Column(scale=1, min_width=340, elem_classes="painel", elem_id="resultado-painel"):
                gr.HTML("<h2>Resultado</h2>", padding=False)
                estado = gr.HTML(visual.CONVERTENDO, visible=False, padding=False)
                info = gr.HTML(visual.VAZIO, elem_id="resultado", padding=False)
                play = gr.Button("Abrir no AutoHotkey", variant="primary", interactive=False)
                ver = gr.Button("Ver no piano", interactive=False, elem_id="ver")
                with gr.Row():
                    dl = gr.DownloadButton("Baixar .ahk", interactive=False)
                    pasta = gr.Button("Abrir pasta")
                gr.HTML(visual.TECLAS, padding=False)
        logs = gr.Button("Deu problema? Abrir registros", size="sm", elem_id="logs")
        sair = gr.Button("Encerrar o Melodix", size="sm", visible=False)
    with gr.Column(elem_id="tela-historico", elem_classes="painel"):
        gr.HTML(visual.HISTORICO, padding=False)
        prontos = gr.UploadButton("Adicionar arquivos .ahk", file_count="multiple", file_types=[".ahk"], type="filepath", elem_id="hist-ahk")
        gr.HTML(visual.LISTA, padding=False)
        escolha = gr.Textbox(visible="hidden", container=False)
        abrir_historico = gr.Button(visible="hidden", elem_id="hist-abrir")
    with gr.Column(elem_id="tela-piano", elem_classes="painel"):
        with gr.Row(elem_id="piano-topo"):
            voltar = gr.Button("← Voltar", size="sm", scale=0, min_width=110, elem_id="voltar")
            titulo = gr.HTML(padding=False)
        gr.HTML(piano.HTML, padding=False)
        previa_dados = gr.Textbox(visible="hidden", container=False)
    gerado = gr.State()

    def limpar():
        return gr.update(value=None, interactive=False), visual.VAZIO, None, *[gr.update(interactive=False)] * 2

    def comecar():
        return *limpar(), gr.update(visible=True), gr.update(value="Convertendo...", interactive=False), gr.update(interactive=False)

    def terminar():
        return gr.update(visible=False), gr.update(value="Converter", interactive=True), gr.update(interactive=True)

    saidas = [dl, info, gerado, play, ver]
    files.change(limpar, None, saidas, show_progress="hidden").then(ordem, files, fila, show_progress="hidden")
    mais.upload(adicionar, [files, mais], files)
    trava = [estado, btn, midi]
    for conversao in (
            btn.click(comecar, None, [*saidas, *trava], show_progress="hidden").then(
                go, [files, nome, keys, bpm, columns, armadura], saidas, show_progress_on=info),
            midi.upload(comecar, None, [*saidas, *trava], show_progress="hidden").then(
                go_midi, [midi, nome, keys, bpm], saidas, show_progress_on=info)):
        conversao.success(terminar, None, trava, show_progress="hidden")
        conversao.failure(terminar, None, trava, show_progress="hidden")
        conversao.success(None, None, None, js="() => window.melodixHistorico()")
    abrir_historico.click(do_historico, escolha, saidas, show_progress="hidden", js="() => window.melodixEscolha")
    prontos.upload(adicionar_ahk, prontos, prontos, show_progress="hidden").then(None, None, None, js="() => window.melodixHistorico()")
    demo.load(ultima, None, saidas, show_progress="hidden")
    play.click(tocar, gerado, None)
    ver.click(ver_no_piano, gerado, [titulo, previa_dados], show_progress="hidden").success(
        None, previa_dados, None, js="d => window.melodixPiano.abrir(d)")
    voltar.click(None, None, None, js="() => window.melodixPiano.fechar()")
    pasta.click(abrir_pasta, None, None)
    logs.click(abrir_logs, None, None)
    # numa aba comum não dá para saber quando a pessoa fechou: aí aparece o botão de encerrar
    demo.load(lambda: gr.update(visible=bool(JANELA and JANELA.no_navegador)), None, sair, show_progress="hidden")
    sair.click(encerrar, None, None)


def servir(jan):
    global JANELA
    JANELA = jan
    try:
        SAIDA.mkdir(exist_ok=True)
    except OSError as e:
        print(f"Aviso: não consegui criar {SAIDA}: {e}")
    demo.queue().launch(server_name="127.0.0.1", server_port=jan.porta, inbrowser=False, quiet=True,
                        prevent_thread_lock=True, allowed_paths=[str(SAIDA), str(historico.PASTA)], theme=visual.tema(), css=visual.CSS + piano.CSS,
                        head=piano.HEAD + "<script>window.melodixTestes=" + json.dumps(historico.titulos_de_teste()).replace("<", "\\u003c") + "</script>"
                        + personalizar.HEAD, app_kwargs={"routes": personalizar.ROTAS + historico.ROTAS})
