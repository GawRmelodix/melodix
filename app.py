"""Início do Melodix: a janela fica na thread principal e a tela (tela.py) carrega por trás."""
import faulthandler
import multiprocessing
import os
import runpy
import sys

if __name__ == "__main__":
    multiprocessing.freeze_support()
    # no .exe não existe "python": o próprio programa se chama de novo para rodar o HOMR e os scripts
    if len(sys.argv) > 1 and sys.argv[1] in ("--homr", "--script"):
        # sem console, o Python pode começar sem saída mesmo com o pipe do programa principal aberto
        for nome, fd in (("stdout", 1), ("stderr", 2)):
            if getattr(sys, nome) is None:
                try:
                    setattr(sys, nome, os.fdopen(fd, "w", encoding="utf-8", errors="replace", buffering=1))
                except OSError:
                    setattr(sys, nome, open(os.devnull, "w", encoding="utf-8"))
            else:
                getattr(sys, nome).reconfigure(encoding="utf-8", errors="replace")
        try:
            faulthandler.enable()       # se cair de vez, ainda diz onde foi
        except Exception:
            pass
        if sys.argv[1] == "--homr":
            from homr.main import main
            sys.argv = ["homr", *sys.argv[2:]]
            sys.exit(main())
        sys.argv = sys.argv[2:]
        runpy.run_path(sys.argv[0], run_name="__main__")
        sys.exit(0)

import janela
import registro
from versao import BASE, VERSAO


def servir(jan):
    """Carrega a parte pesada enquanto a janela mostra "Abrindo..."."""
    try:
        import tela
        jan.liberar_porta()
        tela.servir(jan)
    except Exception:
        registro.erro("A tela não carregou")
        jan.servidor.falhou = True      # a página de espera mostra o aviso


if __name__ == "__main__":
    registro.iniciar(BASE, VERSAO)
    os.environ["GRADIO_ANALYTICS_ENABLED"] = "False"
    os.environ["HF_HUB_DISABLE_TELEMETRY"] = "1"
    # proxy do sistema (empresa, antivírus) não pode interceptar o próprio app
    os.environ["NO_PROXY"] = os.environ["no_proxy"] = ",".join(
        filter(None, [os.environ.get("NO_PROXY"), "localhost,127.0.0.1"]))
    for saida_console in (sys.stdout, sys.stderr):   # console cp1252 do Windows não aceita ♩, ♯ etc.
        if hasattr(saida_console, "reconfigure"):
            saida_console.reconfigure(errors="replace")
    try:
        janela.Janela().mostrar(servir)
    except Exception:
        registro.erro("O programa parou")
        registro.fechar()
        raise
