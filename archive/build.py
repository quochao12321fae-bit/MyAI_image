import numpy as np,json,os,struct,hashlib
from pathlib import Path
import zipfile, subprocess
report=json.loads(Path('Mira-sources.json').read_text())
s=dict(zip([2,24,26],report['sources']))
def fetch(url,file,sha):
 subprocess.run(['curl','-fsSL','--retry','4',url,'-o',file],check=True)
 with open(file,'rb') as stream: assert hashlib.file_digest(stream,'sha256').hexdigest()==sha
for i,v in s.items():
 fetch('https://huggingface.co/'+v['source']+'/resolve/'+v['revision']+'/'+v['path'],f'/tmp/portrait{i}.safetensors',v['sha'])

src={2:0.75,24:0.125,26:0.25}
def read(file):
 with open(file,'rb') as f:
  n=int.from_bytes(f.read(8),'little'); d=json.loads(f.read(n))
  out={}
  for k,v in d.items():
   if k=='__metadata__':continue
   assert v['dtype']=='BF16'
   a,b=v['data_offsets']; assert 0<=a<b<=os.stat(file).st_size-n-8
   out[k]=np.memmap(file,mode='r',dtype='<u2',offset=n+8+a,shape=tuple(v['shape']))
 return out
def fp(t):return (t.astype(np.uint32)<<16).view('f4')
def bf(t):
 z=t.view('u4')
 return ((z+0x7fff+((z>>16)&1))>>16).astype('<u2')
groups={}
for i in src:
 f=f'/tmp/portrait{i}.safetensors'
 with open(f,'rb') as h:assert hashlib.file_digest(h,'sha256').hexdigest()==s[i]['sha']
 data=read(f)
 for key,A in data.items():
  if not key.endswith('.lora_A.weight'):continue
  B=data[key.replace('lora_A','lora_B')]
  prefix=key.split('.',1)[1].removesuffix('.lora_A.weight')
  assert A.shape[0]==B.shape[1]==32
  variants=[(prefix,B)]
  if prefix.endswith('.gate_up'):
   variants=[(prefix[:-7]+name,v) for name,v in zip(['gate_layer','proj'],np.split(B,2))]
  for k,b in variants:
   groups.setdefault(k,[]).append((i,A,b))
assert len(groups)==224
out=Path('Mira-Portrait-v01.safetensors')
header={'__metadata__':{'format':'pt','ss_base_model_version':'Qwen-Image-2.1-Turbo','title':'Mira Portrait 0.1 — Built with Qwen','modification':'Experimental weighted LoRA concatenation. Not trained on Turbo. See Notice.txt.','license':'Qwen Research License'}}
off=0
for k,parts in sorted(groups.items()):
 rank=32*len(parts)
 for letter,shape in [('A',[rank,parts[0][1].shape[1]]),('B',[parts[0][2].shape[0],rank])]:
  end=off+2*shape[0]*shape[1]
  header['transformer.'+k+'.lora_'+letter+'.weight']=dict(dtype='BF16',shape=shape,data_offsets=[off,end])
  off=end
h=json.dumps(header,ensure_ascii=False,separators=(',',':')).encode()
h+=b' '*(-len(h)%8)
with open(out,'wb') as f:
 f.write(struct.pack('<Q',len(h)));f.write(h)
 for k,parts in sorted(groups.items()):
  np.concatenate([a for i,a,b in parts],0).tofile(f)
  np.concatenate([bf(fp(b)*src[i]) for i,a,b in parts],1).tofile(f)
assert hashlib.sha256(out.read_bytes()).hexdigest()==report['sha256']
fetch('https://huggingface.co/chatrlabs/Qwen-Image-2.1-Uncensored-Omni-LoRA-v0.1/resolve/fafbc22b8f9ac5d4a466837fa6608f0979b43ecb/omni_v0.2/chatrlabs-omni-lora-v0.2-bf16.safetensors','omni.bin','ec8559183051f031d94ccc1c86728200aa5f1429317f19b0db7ab7ee809fcb78')
raw=Path('omni.bin').read_bytes()
p=Path('.')
mira=(p/'Mira-Portrait-v01.safetensors').read_bytes()
def parse(buf):
 n=int.from_bytes(buf[:8],'little')
 h=json.loads(buf[8:8+n]);h.pop('__metadata__')
 out={}
 for k,t in h.items():
  assert t['dtype']=='BF16'
  i,j=t['data_offsets']
  out[k]=np.frombuffer(buf,'<u2',(j-i)//2,8+n+i).reshape(t['shape'])
 return out
m,o=parse(mira),parse(raw)
assert len(m)==448 and len(o)==672
name='Mira-Portrait-v01-Omni-v02-Qwen21'
h={'__metadata__':dict(format='pt',title=name+' — Built with Qwen',ss_base_model_version='Qwen-Image-2.1',modification='Modified LoRA. Mira Portrait v0.1 x1 + ChatR Labs Omni v0.2 x1. Base. Experimental on stock Turbo.',license='Qwen Research License')}
out=[];offset=0
def fp(x):return (x.astype('u4')<<16).view('f4')
rng=np.random.default_rng(23);err=[]
for k in sorted(m):
 if '.lora_A.' not in k:continue
 b=k.replace('lora_A','lora_B')
 key='lora_unet_'+k.split('.lora_A')[0].removeprefix('transformer.').replace('.','_')
 a1,b1=m[k],m[b]
 a2,b2=o[key+'.lora_down.weight'],o[key+'.lora_up.weight']
 assert fp(o[key+'.alpha'])==a2.shape[0]==b2.shape[1]==128
 A=np.concatenate([a1,a2]);B=np.concatenate([b1,b2],axis=1)
 x=rng.standard_normal((A.shape[1],2),dtype='f')
 ref=fp(b1)@(fp(a1)@x)+fp(b2)@(fp(a2)@x)
 res=fp(B)@(fp(A)@x)
 err.append(float(np.linalg.norm(ref-res)/np.linalg.norm(ref)))
 for key2,v in [(k,A),(b,B)]:
  assert np.isfinite(fp(v)).all()
  h[key2]=dict(dtype='BF16',shape=v.shape,data_offsets=[offset,offset+v.nbytes])
  offset+=v.nbytes;out.append(v)
assert len(err)==224 and max(err)<1e-5
header=json.dumps(h).encode()
header+=b' '*(-len(header)%8)
digest=hashlib.sha256()
print(len(err),max(err),offset,flush=True)
with zipfile.ZipFile(name+'.zip','x',zipfile.ZIP_DEFLATED,compresslevel=1) as z:
 with z.open(name+'.safetensors','w') as f:
  for part in [len(header).to_bytes(8,'little'),header]+out:
   f.write(part); digest.update(part)
 info=zipfile.ZipInfo('LICENSE.txt',(2027, 1, 2, 3, 9, 22))
 info.external_attr=2172649472
 z.writestr(info,Path(info.filename).read_bytes(),compress_type=zipfile.ZIP_DEFLATED,compresslevel=1)
 info=zipfile.ZipInfo('Mira-sources.json',(2027, 1, 2, 3, 9, 28))
 info.external_attr=2172649472
 z.writestr(info,Path(info.filename).read_bytes(),compress_type=zipfile.ZIP_DEFLATED,compresslevel=1)
 info=zipfile.ZipInfo('Notice.txt',(2027, 1, 2, 3, 25, 24))
 info.external_attr=25165824
 z.writestr(info,Path(info.filename).read_bytes(),compress_type=zipfile.ZIP_DEFLATED,compresslevel=1)
 info=zipfile.ZipInfo('verification.json',(2027, 1, 2, 3, 25, 24))
 info.external_attr=25165824
 z.writestr(info,Path(info.filename).read_bytes(),compress_type=zipfile.ZIP_DEFLATED,compresslevel=1)
 info=zipfile.ZipInfo('Huong-dan.txt',(2027, 1, 2, 3, 25, 24))
 info.external_attr=25165824
 z.writestr(info,Path(info.filename).read_bytes(),compress_type=zipfile.ZIP_DEFLATED,compresslevel=1)

assert digest.hexdigest()==json.loads(Path('verification.json').read_text())['merged_sha256']
with zipfile.ZipFile(name+'.zip') as z,z.open(name+'.safetensors') as f:
 assert hashlib.file_digest(f,'sha256').hexdigest()==digest.hexdigest()
