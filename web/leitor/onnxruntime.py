"""Faz as vezes do onnxruntime dentro do navegador: quem roda os modelos é o ONNX Runtime Web (leitor.js)."""
import json
import types

import numpy as np
from js import melodixModelos
from pyodide.ffi import run_sync, to_js

NOMES = {"bool": np.uint8, "int64": np.int64, "int32": np.int32, "uint8": np.uint8, "float32": np.float32}


class _Saida:
    """Fica do lado do JavaScript até alguém pedir os números: a memória do decodificador nunca vem para o Python."""

    def __init__(self, tensor):
        self.tensor = tensor

    def numpy(self):
        t = self.tensor
        tipo = NOMES[t.type]
        a = np.empty(t.size, tipo)
        if t.size:
            t.data.assign_to(a)
        a = a.reshape(tuple(t.dims.to_py()))
        return a.astype(bool) if t.type == "bool" else a


def _tensor(a):
    a = np.ascontiguousarray(a)
    tipo = str(a.dtype)
    if tipo not in NOMES:
        raise TypeError(f"tipo {tipo} não suportado no navegador")
    dados = a.astype(np.uint8) if tipo == "bool" else a
    return melodixModelos.tensor(tipo, to_js(dados.reshape(-1)), to_js(list(a.shape)))


class OrtValue:
    @staticmethod
    def ortvalue_from_numpy(a, *_):
        return _Saida(_tensor(a))


class _Ligacao:
    def __init__(self):
        self.entradas, self.nomes, self.saidas = {}, [], []

    def bind_cpu_input(self, nome, a):
        self.entradas[nome] = _tensor(a)

    def bind_ortvalue_input(self, nome, v):
        self.entradas[nome] = v.tensor

    def bind_output(self, nome, *_):
        if nome not in self.nomes:
            self.nomes.append(nome)

    def get_outputs(self):
        return self.saidas


class _Info:
    def __init__(self, name):
        self.name = name


class InferenceSession:
    def __init__(self, caminho, sess_options=None, providers=None, **_):
        self.id = run_sync(melodixModelos.abrir(str(caminho)))

    def io_binding(self):
        return _Ligacao()

    def run_with_iobinding(self, iobinding):
        b = iobinding
        r = run_sync(melodixModelos.rodar(self.id, to_js(list(b.entradas)), to_js(list(b.entradas.values())), to_js(b.nomes)))
        b.saidas = [_Saida(t) for t in r]

    def run(self, nomes, entradas, *_):
        nomes = list(nomes or melodixModelos.saidas(self.id))
        r = run_sync(melodixModelos.rodar(self.id, to_js(list(entradas)), to_js([_tensor(np.asarray(v)) for v in entradas.values()]), to_js(nomes)))
        return [_Saida(t).numpy() for t in r]

    def get_inputs(self):
        return [_Info(n) for n in melodixModelos.entradas(self.id)]

    def get_outputs(self):
        return [_Info(n) for n in melodixModelos.saidas(self.id)]

    def get_modelmeta(self):
        return types.SimpleNamespace(custom_metadata_map=json.loads(melodixModelos.dados(self.id)))

    def get_providers(self):
        return ["CPUExecutionProvider"]


class SessionOptions:
    pass


class GraphOptimizationLevel:
    ORT_ENABLE_ALL = 99


def get_available_providers():
    return ["CPUExecutionProvider"]


def get_device():
    return "CPU"


def set_default_logger_severity(*_):
    pass
