"""Tira do decodificador do HOMR a memória que ele recopia a cada nota (42 MB), sem mudar as contas.
A atenção cruzada guarda as linhas da imagem (1280, sempre iguais) e a cada nota acrescenta mais uma cópia de uma mesma linha.
N cópias iguais numa softmax valem o mesmo que uma cópia com log(N) somado: então a imagem é calculada uma vez (cruz_*.onnx)
e o decodificador recebe 1281 linhas fixas e o vetor "repete". Uso: python decodificador.py decoder.onnx pasta (precisa do pacote onnx)."""
import re
import sys
from pathlib import Path

import numpy as np
import onnx
from onnx import TensorProto, helper, numpy_helper

origem, pasta = Path(sys.argv[1]), Path(sys.argv[2])
M = onnx.load(origem)
g = M.graph
CRUZ = [i for i in range(32) if i % 4 >= 2]
mha = {n.input[6]: n for n in g.node if n.op_type == "MultiHeadAttention"}
camadas = [mha[f"cache_in{i}"].name.split("_")[1] for i in CRUZ[::2]]       # as que olham para a imagem
da_imagem = [n for n in g.node if n.output[0].startswith("context_quant") or any(re.search(rf"/layers\.{c}\.1/to_[kv]/", o) for c in camadas for o in n.output)]
saidas, ini = [], {i.name: i for i in g.initializer}
nos = list(da_imagem)
for i in CRUZ:
    kv = mha[f"cache_in{i - i % 2}"].input[1 + i % 2]
    nos += [helper.make_node("Reshape", [kv, "forma"], [f"r{i}"]), helper.make_node("Transpose", [f"r{i}"], [f"cruz{i}"], perm=[0, 2, 1, 3])]
    saidas.append(helper.make_tensor_value_info(f"cruz{i}", TensorProto.FLOAT, [1, 8, "linhas", 64]))
usados = {x for n in nos for x in n.input}
ctx = helper.make_tensor_value_info("context", TensorProto.FLOAT, [1, "linhas", 512])
A = helper.make_model(helper.make_graph(nos, "cruz", [ctx], saidas, [i for n, i in ini.items() if n in usados] + [numpy_helper.from_array(np.array([1, -1, 8, 64]), "forma")]),
                      opset_imports=M.opset_import, ir_version=M.ir_version)

fora = {id(n) for n in da_imagem}
novos = []
for n in g.node:
    if id(n) in fora:
        continue
    if n.op_type == "MultiHeadAttention" and n.input[6].startswith("cache_in") and int(n.input[6][8:]) in CRUZ:
        i = int(n.input[6][8:])
        q = n.input[0]
        del n.input[:]
        n.input.extend([q, f"cruz{i}", f"cruz{i + 1}", "", "", "repete"])
        del n.output[1:]
    if n.op_type == "Einsum":
        n.input[1] = n.input[1].replace("cache_out", "cruz")
    if n.op_type == "Softmax" and re.search(r"/attend/", n.output[0]):
        novos.append(helper.make_node("Add", [n.input[0], "repete"], [n.output[0] + "_soma"]))
        n.input[0] = n.output[0] + "_soma"
    novos.append(n)
del g.node[:]
g.node.extend(novos)
usados = {x for n in g.node for x in n.input} | {x for n in g.node for a in n.attribute if a.type == 5 for k in a.g.node for x in k.input}
for lista, fica in ((g.initializer, lambda i: i.name in usados), (g.input, lambda i: i.name in usados), (g.output, lambda o: not (o.name.startswith("cache_out") and int(o.name[9:]) in CRUZ))):
    vivos = [i for i in lista if fica(i)]
    del lista[:]
    lista.extend(vivos)
g.input.extend([helper.make_tensor_value_info(f"cruz{i}", TensorProto.FLOAT, [1, 8, "linhas", 64]) for i in CRUZ])
g.input.append(helper.make_tensor_value_info("repete", TensorProto.FLOAT, [1, 1, 1, "linhas"]))
del g.value_info[:]
pasta.mkdir(parents=True, exist_ok=True)
onnx.save(A, pasta / ("cruz_" + origem.name))
onnx.save(M, pasta / origem.name)
print([i.name for i in g.input if "c" in i.name[:1]][:4], len(g.input), len(g.output), [(f.name[:12], f.stat().st_size) for f in pasta.iterdir()])