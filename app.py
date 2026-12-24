import inspect
import multiprocessing
import os
import runpy
import subprocess
import sys
import traceback
from pathlib import Path

CONGELADO = getattr(sys, "frozen", False)     # rodando como Melodix.exe
if __name__ == "__main__":
    multiprocessing.freeze_support()
    # no .exe não existe "python": o próprio programa se chama de novo para rodar o HOMR e os scripts
    if len(sys.argv) > 1 and sys.argv[1] in ("--homr", "--script"):
        for s in (sys.stdout, sys.stderr):
            s.reconfigure(encoding="utf-8", errors="replace")
        if sys.argv[1] == "--homr":
            from homr.main import main
            sys.argv = ["homr", *sys.argv[2:]]
            sys.exit(main())
        sys.argv = sys.argv[2:]
        runpy.run_path(sys.argv[0], run_name="__main__")
        sys.exit(0)

os.environ["GRADIO_ANALYTICS_ENABLED"] = "False"
os.environ["HF_HUB_DISABLE_TELEMETRY"] = "1"
# proxy do sistema (empresa, antivírus) não pode interceptar o próprio app
os.environ["NO_PROXY"] = os.environ["no_proxy"] = ",".join(
    filter(None, [os.environ.get("NO_PROXY"), "localhost,127.0.0.1"]))
for saida_console in (sys.stdout, sys.stderr):   # console cp1252 do Windows não aceita ♩, ♯ etc.
    if hasattr(saida_console, "reconfigure"):
        saida_console.reconfigure(errors="replace")

import gradio as gr

from scripts.pipeline import SAIDA, convert

# AutoHotkey portátil que vai junto na pasta do programa
AHK = (Path(sys.executable).parent if CONGELADO else Path(__file__).parent) / "AutoHotkey" / "AutoHotkey64.exe"


def go(files, nome, keys, bpm, columns, armadura, progress=gr.Progress()):
    if not files:
        raise gr.Error("Arraste um print ou PDF.")
    try:
        out, i = convert(files, 88 if keys.startswith("88") else 61, bpm if bpm and bpm > 0 else None,
                         {"Automático": "auto"}.get(columns, columns), lambda f, m: progress(f, desc=m),
                         None if armadura == "Automática" else int(armadura), nome=nome)
    except RuntimeError as e:
        raise gr.Error(str(e), duration=None)
    except Exception as e:
        if sys.stderr:
            traceback.print_exc()
        raise gr.Error(f"Não consegui converter ({type(e).__name__}: {e}). Tente outro print com mais zoom.",
                       duration=None)
    msg = (f"**{i['notas']} notas** → **{i['teclas']} teclas geradas** ({i['confirmadas']} confirmadas) · "
           f"pico **{i['pico']}/s** · limite **{i['limite']}/s** · **{i['presas']} teclas presas** · "
           f"{i['paginas']} página(s)")
    if i["salvo"]:
        msg += f"\n\nSalvo em: `{i['salvo']}`"
    if i["confirmadas"] < i["notas"]:
        msg += (f"\n\n⚠️ {i['notas'] - i['confirmadas']} nota(s) a menos: notas quase simultâneas na mesma tecla "
                "ou acorde apertado demais.")
    for aviso in i["avisos"]:
        msg += f"\n\n⚠️ {aviso}"
    msg += "\n\nA leitura óptica pode errar notas ou ritmo: ouça e confira."
    return gr.update(value=str(out), interactive=True), msg, str(out), gr.update(interactive=True)


def tocar(caminho):
    """Abre o .ahk gerado no AutoHotkey que acompanha o programa (depois é só F1 no jogo)."""
    if not caminho or not os.path.isfile(caminho):
        raise gr.Error("Converta uma partitura primeiro.")
    if AHK.is_file():
        subprocess.Popen([str(AHK), caminho])
    elif hasattr(os, "startfile"):
        os.startfile(caminho)
    else:
        raise gr.Error("AutoHotkey não encontrado.")
    gr.Info("Script aberto. Clique no piano do jogo e aperte F1 (F2 para).")


def adicionar(atuais, novos):
    """Acrescenta ao fim da fila, sem mexer na ordem do que já estava."""
    return [*(atuais or []), *(novos or [])]


def ordem(files):
    if not files:
        return ""
    return "**Ordem de leitura:** " + " → ".join(f"{n}. `{os.path.basename(f)}`" for n, f in enumerate(files, 1))


with gr.Blocks(title="Melodix", analytics_enabled=False, delete_cache=(3600, 86400)) as demo:
    gr.Markdown("## Melodix\nPartitura → AHK, sem internet")
    tipos = [".png", ".jpg", ".jpeg", ".pdf"]
    # arrastar para reordenar só existe em versões recentes do Gradio
    extra = {"allow_reordering": True} if "allow_reordering" in inspect.signature(gr.File).parameters else {}
    files = gr.File(label="Arraste os prints ou o PDF (lidos na ordem da lista)", file_count="multiple",
                    file_types=tipos, type="filepath", **extra)
    mais = gr.UploadButton("➕ Adicionar ao fim da fila", file_count="multiple", file_types=tipos, type="filepath")
    fila = gr.Markdown()
    nome = gr.Textbox(label="Nome da música", placeholder="vazio = nome do primeiro arquivo", max_lines=1)
    btn = gr.Button("Converter", variant="primary")
    info = gr.Markdown()
    dl = gr.DownloadButton("Baixar .ahk", interactive=False)
    play = gr.Button("▶ Abrir no AutoHotkey", interactive=False)
    gerado = gr.State()
    with gr.Accordion("⚙️ Configurações avançadas (opcional)", open=False):
        with gr.Row():
            keys = gr.Radio(["61 teclas", "88 teclas"], value="61 teclas", label="Teclado")
            bpm = gr.Number(label="BPM (vazio = partitura ou 120, 5% mais lento)", value=None, minimum=0, maximum=400)
            columns = gr.Dropdown(["Automático", "1", "2", "3"], value="Automático", label="Páginas lado a lado")
            armadura = gr.Dropdown([("Automática", "Automática")] +
                                   [(f"{abs(n)} {'♯' if n > 0 else '♭' if n < 0 else 'sem acidentes'}", str(n))
                                    for n in range(-7, 8)], value="Automática", label="Armadura")
    off = lambda: (gr.update(value=None, interactive=False), "", None, gr.update(interactive=False))
    saidas = [dl, info, gerado, play]
    files.change(off, None, saidas).then(ordem, files, fila)
    mais.upload(adicionar, [files, mais], files)
    btn.click(off, None, saidas).then(go, [files, nome, keys, bpm, columns, armadura], saidas)
    play.click(tocar, gerado, None)

if __name__ == "__main__":
    try:
        SAIDA.mkdir(exist_ok=True)
    except OSError as e:
        print(f"Aviso: não consegui criar {SAIDA}: {e}")
    demo.queue().launch(server_name="127.0.0.1", inbrowser=True, allowed_paths=[str(SAIDA)])
