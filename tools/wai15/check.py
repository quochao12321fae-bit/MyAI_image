import json
import re
import subprocess
import sys
import zipfile
from pathlib import Path

mode, kit, path = sys.argv[1:4]
if mode == "input":
    sys.path.insert(0, kit)
    import npuforge_pc as n
    with open(path, "rb") as f:
        size = int.from_bytes(f.read(8), "little")
        if not 0 < size <= 1048568:
            raise ValueError("Sai kích thước metadata")
        header = json.loads(f.read(size))
    if n.detect_family(header) != "SDXL" or header["model.diffusion_model.input_blocks.0.0.weight"]["shape"][1] != 4:
        raise ValueError("Cần checkpoint SDXL 4 kênh")
    n.validate(n.Kit(kit), header, n.MODELS["SDXL"], "components_sdxl")
    print("SDXL UNet + CLIP OK")
elif mode == "output":
    arch, soc = sys.argv[4:6]
    bins = ["unet.bin", "vae_encoder.bin", "vae_decoder.bin"]
    required = bins + ["tokenizer.json", "clip.mnn", "clip_2.mnn", "clip_2.mnn.weight",
                       "pos_emb.bin", "pos_emb_2.bin", "token_emb.bin", "token_emb_2.bin", "qnn_context.txt"]
    with zipfile.ZipFile(path) as z:
        for name in required:
            if z.namelist().count(name) != 1 or not z.getinfo(name).file_size:
                raise ValueError(name)
        if z.testzip() is not None:
            raise ValueError("ZIP CRC")
    result = subprocess.check_output([str(Path(kit)/"npuforge-pc"), "inspect", path], text=True)
    print(result)
    for name in bins:
        if not re.search(r"^"+re.escape(name)+r": \d+ bytes, dspArch "+arch[1:]+r", socModel "+soc+",", result, re.M):
            raise ValueError("Sai đích QNN hoặc không đọc được " + name)
else:
    raise ValueError(mode)
