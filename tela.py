"""A tela do Melodix e o que cada botão faz."""
import os
import subprocess
import time
from pathlib import Path

import gradio as gr

import registro
import visual
from janela import encerrar
from scripts.instrumentos import NaoEhPiano
from scripts.pipeline import SAIDA, convert
from versao import BASE, VERSAO

JANELA = None                   # preenchida por servir()
# AutoHotkey portátil que vai junto na pasta do programa
AHK = BASE / "AutoHotkey" / "AutoHotkey64.exe"


def falha(mensagem, titulo=None):
    """Mostra o erro no painel. Não usa raise: o Gradio pararia ali e a tela ficaria em "Convertendo"."""
    return gr.update(value=None, interactive=False), visual.falhou(mensagem, titulo), None, gr.update(interactive=False)


def go(files, nome, keys, bpm, columns, armadura, progress=gr.Progress()):
    if not files:
        return falha("Adicione um print ou PDF da partitura.")
    inicio = time.monotonic()
    registro.anotar(f"Conversão: {[(os.path.basename(f), os.path.getsize(f)) for f in files]} | nome={nome!r} | "
                    f"{keys} | BPM={bpm} | páginas={columns} | armadura={armadura}")

    def etapa(fracao, texto):
        registro.anotar(f"{fracao:.0%} {texto}")
        progress(fracao, desc=texto)

    try:
        out, i = convert(files, 88 if keys.startswith("88") else 61, bpm if bpm and bpm > 0 else None,
                         {"Automático": "auto"}.get(columns, columns), etapa,
                         None if armadura == "Automática" else int(armadura), nome=nome)
    except NaoEhPiano as e:
        registro.anotar(f"Não é de piano: {e}")
        return falha(str(e), "Isso não é de piano")
    except Exception as e:
        registro.erro(f"FALHOU em {time.monotonic() - inicio:.0f}s")
        # RuntimeError traz mensagem escrita para o usuário; o resto é inesperado
        return falha(str(e) if isinstance(e, RuntimeError) else
                     f"Não consegui converter ({type(e).__name__}: {e}). Tente outro print com mais zoom.")
    registro.anotar(f"Pronto em {time.monotonic() - inicio:.0f}s: {i}")
    return (gr.update(value=str(out), interactive=True), visual.resultado(Path(out).stem, i), str(out),
            gr.update(interactive=True))


def tocar(caminho):
    """Abre o .ahk gerado no AutoHotkey que acompanha o programa (depois é só F1 no jogo)."""
    if not caminho or not os.path.isfile(caminho):
        raise gr.Error("Converta uma partitura primeiro.")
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
    gr.HTML(visual.TOPO.format(versao=VERSAO), padding=False)
    tipos = [".png", ".jpg", ".jpeg", ".pdf"]
    with gr.Row(equal_height=False):
        with gr.Column(scale=1, min_width=340, elem_classes="painel"):
            gr.HTML("<h2>Partitura</h2>", padding=False)
            files = gr.File(label="Prints ou PDF, na ordem da música", file_count="multiple", file_types=tipos,
                            type="filepath", allow_reordering=True, height=190)
            fila = gr.HTML(visible=False, padding=False)
            mais = gr.UploadButton("Adicionar mais páginas", file_count="multiple", file_types=tipos, type="filepath",
                                   size="sm")
            nome = gr.Textbox(label="Nome da música", placeholder="Vazio usa o nome do primeiro arquivo", max_lines=1)
            with gr.Accordion("Ajustes", open=False):
                keys = gr.Radio(["61 teclas", "88 teclas"], value="61 teclas", label="Teclado do jogo")
                bpm = gr.Number(label="BPM", info="Vazio segue a partitura, com as mudanças e os accel. (5% mais lento)", value=None,
                                minimum=0, maximum=400)
                columns = gr.Dropdown(["Automático", "1", "2", "3"], value="Automático", label="Páginas lado a lado")
                armadura = gr.Dropdown([("Automática", "Automática")] +
                                       [(f"{abs(n)} {'♯' if n > 0 else '♭'}" if n else "Sem acidentes", str(n))
                                        for n in range(-7, 8)], value="Automática", label="Armadura")
            btn = gr.Button("Converter", variant="primary", elem_id="converter")
        with gr.Column(scale=1, min_width=340, elem_classes="painel"):
            gr.HTML("<h2>Resultado</h2>", padding=False)
            estado = gr.HTML(visual.CONVERTENDO, visible=False, padding=False)
            info = gr.HTML(visual.VAZIO, elem_id="resultado", padding=False)
            play = gr.Button("Abrir no AutoHotkey", variant="primary", interactive=False)
            with gr.Row():
                dl = gr.DownloadButton("Baixar .ahk", interactive=False)
                pasta = gr.Button("Abrir pasta")
            gr.HTML(visual.TECLAS, padding=False)
    logs = gr.Button("Deu problema? Abrir registros", size="sm", elem_id="logs")
    sair = gr.Button("Encerrar o Melodix", size="sm", visible=False)
    gerado = gr.State()

    def limpar():
        return gr.update(value=None, interactive=False), visual.VAZIO, None, gr.update(interactive=False)

    def comecar():
        return *limpar(), gr.update(visible=True), gr.update(value="Convertendo...", interactive=False)

    def terminar():
        return gr.update(visible=False), gr.update(value="Converter", interactive=True)

    saidas = [dl, info, gerado, play]
    files.change(limpar, None, saidas, show_progress="hidden").then(ordem, files, fila, show_progress="hidden")
    mais.upload(adicionar, [files, mais], files)
    conversao = btn.click(comecar, None, [*saidas, estado, btn], show_progress="hidden").then(
        go, [files, nome, keys, bpm, columns, armadura], saidas, show_progress_on=info)
    conversao.success(terminar, None, [estado, btn], show_progress="hidden")
    conversao.failure(terminar, None, [estado, btn], show_progress="hidden")
    play.click(tocar, gerado, None)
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
                        prevent_thread_lock=True, allowed_paths=[str(SAIDA)], theme=visual.tema(), css=visual.CSS)
