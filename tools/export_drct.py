"""Rebuild app/src/main/assets/upscale/drct.onnx from the pinned drct.safetensors.

Use torch 2.6 CPU, safetensors, onnx, and drct.py from
https://github.com/muslll/neosr/blob/dc4e3742132bae2c2aa8e8d16de3a9fcec6b1a74/neosr/archs/drct_arch.py
Remove neosr imports and registry decorators. Replace the net_opt assignment
with upscale=4 and to_2tuple=nn.modules.utils._pair. Drop path is off in eval.
Run in a scratch directory with both files. Only ship the external-data graph.
"""
import json
import torch
import onnx
from onnx.external_data_helper import set_external_data
from safetensors.torch import load_file
from drct import drct_l

model = drct_l(drop_path_rate=0).eval()
model.load_state_dict(load_file("drct.safetensors"))
with torch.no_grad():
    torch.onnx.export(model, torch.rand(1, 3, 64, 64), "raw.onnx",
                      input_names=["input"], output_names=["output"],
                      opset_version=17, do_constant_folding=False)

graph = onnx.load("raw.onnx")
with open("drct.safetensors", "rb") as weights:
    header = json.loads(weights.read(int.from_bytes(weights.read(8), "little")))
    start = weights.tell()
    for tensor in graph.graph.initializer:
        a, b = header[tensor.name]["data_offsets"]
        weights.seek(start + a)
        if tensor.raw_data != weights.read(b - a):
            raise ValueError(tensor.name)
        set_external_data(tensor, "drct.safetensors", start + a, b - a)
        tensor.ClearField("raw_data")
with open("drct.onnx", "wb") as output:
    output.write(graph.SerializeToString())
