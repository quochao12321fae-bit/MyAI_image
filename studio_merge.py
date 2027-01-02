import json,hashlib,sys,os,re
import numpy as np
from pathlib import Path
base_sha='f116b0c78ff441467b0cdc8f1936e1ed18ea31e9997c7b132b1b8db533f0bd04'
adapter_sha='2d08ce7dc2ccdaec0d736e81b314159dc9da0153c4a519d7a55512640dea172f'
def header(path):
    with open(path,'rb') as f:
        n=int.from_bytes(f.read(8),'little')
        h=json.loads(f.read(n))
        h.pop('__metadata__',None)
        return h,n+8
def digest(path):
    with open(path,'rb') as f:return hashlib.file_digest(f,'sha256').hexdigest()
def plan(base,lora):
    aliases={}
    for k in base:
        for prefix,root in [('model.diffusion_model.','lora_unet_'),('conditioner.embedders.0.transformer.','lora_te1_')]:
            if k.startswith(prefix) and k.endswith('.weight'):
                aliases[root+k[len(prefix):-7].replace('.','_')]=(k,None)
    for i in range(32):
        key=f'lora_te2_text_model_encoder_layers_{i}_'
        dest=f'conditioner.embedders.1.model.transformer.resblocks.{i}.'
        for j,x in enumerate('qkv'):
            aliases[key+'self_attn_'+x+'_proj']=(dest+'attn.in_proj_weight',j)
        for src,target in [('mlp_fc1','mlp.c_fc'),('mlp_fc2','mlp.c_proj'),('self_attn_out_proj','attn.out_proj')]:
            aliases[key+src]=(dest+target+'.weight',None)
    pairs={}
    for name in sorted(x[:-6] for x in lora if x.endswith('.alpha')):
        key,part=aliases[name]
        shape=base[key]['shape']
        down=lora[name+'.lora_down.weight']['shape']
        up=lora[name+'.lora_up.weight']['shape']
        assert shape[0]==up[0]*(3 if part is not None else 1) and np.prod(shape[1:])==np.prod(down[1:]) and down[0]==up[1]==20 and np.prod(up[2:])==1,name
        pairs.setdefault(key,[]).append((name,part))
    assert sum(map(len,pairs.values()))==1052 and len(lora)==3156
    print('Matched 1052 modules across',len(pairs),'weights',flush=True)
    return pairs
def run(base,adapter,check=False):
    h,off=header(base)
    l,lo=header(adapter)
    pairs=plan(h,l)
    assert digest(adapter)==adapter_sha
    if check:return
    assert digest(base)==base_sha and all(t['dtype']=='F16' for t in h.values())
    raw=np.memmap(base,mode='r+',dtype='uint8')
    aux=np.memmap(adapter,mode='r',dtype='uint8')
    def item(buf,header,offset,k):
        t=header[k]
        assert t['dtype']=='F16'
        return np.ndarray(t['shape'],dtype='<f2',buffer=buf,offset=offset+t['data_offsets'][0])
    def get(k):return item(aux,l,lo,k).astype('f4')
    def scan(buf,header,offset,label):
        failures=[]
        for k in header:
            arr=item(buf,header,offset,k)
            bad=np.count_nonzero((arr.view('<u2') & 0x7c00)==0x7c00)
            if bad:failures.append((k,int(bad),arr.size))
        print(label,len(failures),sum(x[1] for x in failures),failures[:15],flush=True)
        return failures
    assert not scan(aux,l,lo,'invalid adapter')
    failures=scan(raw,h,off,'invalid source')
    prefix='conditioner.embedders.0.transformer.'
    expected={prefix+'text_model.encoder.layers.11.'+key+'.weight' for key in
              ['mlp.fc1','mlp.fc2','self_attn.k_proj','self_attn.q_proj','self_attn.v_proj','self_attn.out_proj']}
    if {k for k,_,_ in failures}!=expected or not all(n==size for _,n,size in failures):
        raise ValueError('Unexpected source corruption, refusing automatic replacement')
    repair_sha='660c6f5b1abae9dc498ac2d21e1347d2abdb0cf6c0c0c8576cd796491d9a6cdd'
    assert digest('clip.safetensors')==repair_sha
    ch,co=header('clip.safetensors')
    clip=np.memmap('clip.safetensors',mode='r',dtype='uint8')
    for k in sorted(expected):
        dst=item(raw,h,off,k)
        src=item(clip,ch,co,k.removeprefix(prefix))
        assert src.shape==dst.shape and np.isfinite(src).all() and np.any(src)
        dst[:]=src
    print('Restored 6 CLIP-L matrices from SDXL base 1.0',flush=True)
    assert not scan(raw,h,off,'invalid repaired base')
    untouched={k:hashlib.sha256(item(raw,h,off,k)).digest() for k in h if k not in pairs}
    checks={}
    changed=0
    for k,parts in pairs.items():
        target=item(raw,h,off,k)
        for name,part in parts:
            view=target if part is None else np.split(target,3,axis=0)[part]
            d=get(name+'.lora_down.weight')
            u=get(name+'.lora_up.weight')
            scale=get(name+'.alpha').item()/d.shape[0]
            delta=u.reshape(u.shape[0],-1)@d.reshape(d.shape[0],-1)
            result=(view.astype('f4')+scale*delta.reshape(view.shape)).astype('<f2')
            assert np.isfinite(result).all(), (name,scale,np.max(np.abs(view)),np.max(np.abs(delta)))
            changed+=int(np.any(result!=view))
            view[:]=result
        checks[k]=hashlib.sha256(target).digest()
    raw.flush()
    assert not scan(raw,h,off,'invalid output')
    for k,v in checks.items():assert hashlib.sha256(item(raw,h,off,k)).digest()==v
    assert all(hashlib.sha256(item(raw,h,off,k)).digest()==v for k,v in untouched.items())
    print('Untouched tensors verified',len(untouched))
    from safetensors import safe_open
    with safe_open(base,framework='numpy') as f:assert len(f.keys())==2515
    name='WAI-Illustrious-v17-Studio-Detail.safetensors'
    os.rename(base,name)
    report=dict(file=name,restored=sorted(expected),repair_sha256=repair_sha,repair_source="stabilityai/stable-diffusion-xl-base-1.0/text_encoder/model.fp16.safetensors",sha256=digest(name),source_sha256=base_sha,adapter_sha256=adapter_sha,matched=1052,changed=changed,scale=1.0,bytes=os.stat(name).st_size)
    print(report)
    Path('merge.json').write_text(json.dumps(report,indent=2))
    Path('SHA256SUMS').write_text(report['sha256']+'  '+name+'\n')
if __name__=='__main__':run(sys.argv[1],sys.argv[2],'--check' in sys.argv)
