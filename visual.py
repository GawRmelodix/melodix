"""Aparência do Melodix: tema, CSS e os trechos de HTML da tela."""
import base64
import io
from html import escape

import gradio as gr
from PIL import Image

from versao import BASE

CSS = """
:root{--fundo:#1a1130;--painel:#271a47;--campo:#35255e;--linha:#523d86;--texto:#f6f2ff;--suave:#c3b8e0;--azul:#a8dcff}
body,gradio-app,.gradio-container{color:var(--texto)}
.gradio-container{width:100%!important;max-width:1120px!important;margin:0 auto!important;padding:0!important}
.gradio-container main{max-width:none!important;padding:0 8px!important}
.painel .html-container{padding:0!important}
footer{display:none!important}
#topo{display:flex;align-items:center;gap:14px;padding:2px 0 8px}
#topo svg{width:44px;height:44px;flex:none}
#topo h1{margin:0;font-size:25px;line-height:1.15;font-weight:650;color:var(--texto)}
#topo p{margin:2px 0 0;color:var(--suave);font-size:14px}
#topo .versao{margin-left:auto;color:var(--suave);font-size:13px}
.painel{gap:14px!important;border-radius:14px!important;padding:18px!important}
.painel h2{margin:0;font-size:16px;font-weight:600;color:var(--texto)}
#converter{min-height:50px;font-size:16px;font-weight:650}
#resultado{min-height:230px}
.falhou{padding:14px 16px;border-radius:10px;background:#4a1d3f;color:#ffd9e6;overflow-wrap:anywhere}
.falhou b{color:#fff}.falhou p{margin:6px 0 0;font-size:14px}
.vazio{display:grid;place-content:center;justify-items:center;gap:6px;min-height:200px;text-align:center;color:var(--suave)}
.vazio b{color:var(--texto);font-weight:600}
.numeros{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:10px;margin:0 0 14px}
.numeros div{background:var(--campo);border-radius:10px;padding:12px 14px}
.numeros b{display:block;font-size:23px;line-height:1.2;font-weight:650;color:var(--azul);font-variant-numeric:tabular-nums}
.numeros span{color:var(--suave);font-size:13px}
.andamento{margin:0 0 14px;padding:12px 14px;border-radius:10px;background:var(--campo);color:var(--azul);font-weight:600;font-variant-numeric:tabular-nums}
.andamento span{display:block;color:var(--suave);font-size:13px;font-weight:400}
.convertendo{display:flex;align-items:center;gap:12px;padding:12px 14px;border-radius:10px;border:1px solid var(--azul);background:var(--campo);color:var(--suave);font-size:14px}
.convertendo b{color:var(--azul);font-size:16px}
.barras{display:flex;gap:3px;flex:none}
.barras i{width:6px;height:24px;border-radius:0 0 3px 3px;background:var(--texto);animation:tecla 1s infinite}
.barras i:nth-child(2){animation-delay:.15s}.barras i:nth-child(3){animation-delay:.3s}.barras i:nth-child(4){animation-delay:.45s}
@keyframes tecla{0%,60%,100%{background:var(--texto)}25%{background:var(--azul)}}
@media(prefers-reduced-motion:reduce){.barras i{animation:none}}
#logs{align-self:center;width:auto;min-width:0;background:none;border:none;box-shadow:none;color:var(--suave);font-weight:400;text-decoration:underline}
.pronto{margin:0 0 12px;font-weight:600;color:var(--texto);overflow-wrap:anywhere}
.aviso{margin:0 0 8px;padding:10px 12px;border-radius:10px;background:#3a2f17;color:#ffe2a3;font-size:14px;overflow-wrap:anywhere}
.nota{margin:10px 0 0;color:var(--suave);font-size:13px;overflow-wrap:anywhere}
.fila{margin:0;padding-left:22px;color:var(--suave);font-size:14px;overflow-wrap:anywhere}
.teclas{display:flex;flex-wrap:wrap;gap:8px 16px;color:var(--suave);font-size:13px}
.teclas kbd{background:var(--campo);border:1px solid var(--azul);border-bottom-width:3px;border-radius:6px;
padding:1px 7px;color:var(--texto);font:600 12px "Segoe UI",sans-serif}
button:focus-visible,input:focus-visible{outline:2px solid var(--azul)!important;outline-offset:2px}
"""

TOPO = """<div id="topo"><img src="data:image/webp;base64,{logo}" alt="">
<div><h1>Melodix</h1><p>Sua música, do seu jeito</p></div>
<nav id="abas" aria-label="Partes do Melodix"><button type="button" data-aba="converter" aria-pressed="true">Converter</button>
<button type="button" data-aba="personalizar" aria-pressed="false">Personalização</button>
<button type="button" data-aba="ajuda">Achar partituras</button></nav><span class="versao">v{versao}</span></div>"""


def topo(versao):
    logo = Image.open(BASE / "tema" / "logo.webp")
    logo.thumbnail((128, 128))
    dados = io.BytesIO()
    logo.save(dados, "WEBP", quality=90)
    return TOPO.format(versao=versao, logo=base64.b64encode(dados.getvalue()).decode())


VAZIO = """<div class="vazio"><b>Nenhuma música convertida ainda</b>
<span>Adicione a partitura e clique em Converter, ou escolha um MIDI.</span></div>"""

CONVERTENDO = """<div class="convertendo" role="status"><span class="barras" aria-hidden="true"><i></i><i></i><i></i><i></i></span>
<span><b>Convertendo...</b> Pode levar alguns minutos. Não feche o Melodix.</span></div>"""

TECLAS = """<div class="teclas"><span><kbd>F1</kbd> tocar</span><span><kbd>F2</kbd> parar</span>
<span><kbd>F3</kbd> pausar</span><span><kbd>Esc</kbd> sair</span></div>"""


def tema():
    t = gr.themes.Base(primary_hue="sky", neutral_hue="slate", radius_size="lg",
                       font=["Segoe UI", "system-ui", "sans-serif"], font_mono=["Consolas", "monospace"])
    cores = {"body_background_fill": "var(--fundo)", "body_text_color": "var(--texto)", "body_text_color_subdued": "var(--suave)",
             "background_fill_primary": "var(--painel)", "background_fill_secondary": "var(--painel)",
             "block_background_fill": "var(--painel)", "block_border_color": "var(--linha)", "border_color_primary": "var(--linha)",
             "block_label_background_fill": "var(--painel)", "block_label_text_color": "var(--suave)",
             "block_title_text_color": "var(--texto)", "input_background_fill": "var(--campo)", "input_border_color": "var(--linha)",
             "input_placeholder_color": "var(--suave)", "link_text_color": "var(--azul)",
             "table_odd_background_fill": "var(--campo)", "table_even_background_fill": "var(--campo)",
             "button_primary_background_fill": "var(--botao)", "button_primary_background_fill_hover": "var(--botao-forte)",
             "button_primary_text_color": "var(--texto-botao)",
             "button_secondary_background_fill": "var(--botao2)", "button_secondary_background_fill_hover": "var(--botao2-forte)",
             "button_secondary_text_color": "var(--texto)"}
    return t.set(**cores, **{f"{nome}_dark": cor for nome, cor in cores.items()})


def fila(nomes):
    if len(nomes) < 2:
        return ""
    return '<ol class="fila">' + "".join(f"<li>{escape(n)}</li>" for n in nomes) + "</ol>"


def falhou(mensagem, titulo=None):
    """`titulo` é para o que não é defeito do programa: aí não faz sentido pedir os registros."""
    ajuda = "" if titulo else "<p>Se continuar, clique em Abrir registros e envie o arquivo mais recente.</p>"
    return (f'<div class="falhou" role="alert"><b>{escape(titulo or "Não deu para converter")}</b>'
            f"<p>{escape(mensagem)}</p>{ajuda}</div>")


def resultado(titulo, i):
    avisos = list(i["avisos"])
    if i["confirmadas"] < i["notas"]:
        avisos.insert(0, f"{i['notas'] - i['confirmadas']} nota(s) a menos: notas quase simultâneas na mesma tecla "
                         "ou acorde apertado demais.")
    midi = i["paginas"] is None
    numeros = [(i["notas"], "notas lidas"), (i["confirmadas"], "notas que vão tocar"), (f"{i['pico']}/s", "pico de teclas")]
    if not midi:
        numeros.insert(2, (i["paginas"], "página" if i["paginas"] == 1 else "páginas"))
    html = f'<p class="pronto">{escape(titulo)}</p><div class="numeros">'
    html += "".join(f"<div><b>{escape(str(n))}</b><span>{r}</span></div>" for n, r in numeros) + "</div>"
    if i.get("andamento"):
        html += (f'<p class="andamento"><span>BPM {"do MIDI" if midi else "da partitura"}</span>'
                 f'{" → ".join(map(str, i["andamento"]))}</p>')
    html += "".join(f'<p class="aviso">{escape(str(a))}</p>' for a in avisos)
    if i["presas"]:
        html += f'<p class="aviso">{i["presas"]} tecla(s) podem ficar presas.</p>'
    if i["salvo"]:
        html += f'<p class="nota">Salvo em {escape(i["salvo"])}</p>'
    return html if midi else html + '<p class="nota">A leitura pode errar notas ou ritmo. Ouça e confira.</p>'
