import numpy as np,json,subprocess,hashlib,collections
sources=[('Muapi/hentai-studio-quality-anima-illustriousxl-zimageturbo/resolve/47538a788c8f75b6b4b0e61c3a002253844546b8/hentai-studio-quality-anima-illustriousxl-zimageturbo.safetensors','07084f6a7264e8a0aa2a5d6a461ce27c6046473c8975df1aaae6b7992e0d4f6c'),('ThatCultivator/Smooth-Detailer-Booster-Illustrious-XL/resolve/a018ee6fd2a6be474cb7b62916ec504fed14dce4/Smooth_Booster_v3.safetensors','3f0101389f85a995bb5672d5b364c32d9f1c96eeb5083fc511c5ccc762f41966')]
def fetch(src):
 url,sha=src
 raw=subprocess.check_output(['curl','-fsSL','--retry','2','https://huggingface.co/'+url])
 assert hashlib.sha256(raw).hexdigest()==sha,len(raw)
 n=int.from_bytes(raw[:8],'little');h=json.loads(raw[8:8+n]);m=h.pop('__metadata__',{})
 print(len(h),m.get('ss_sd_model_name'),m.get('ss_network_dim'),list(h)[:3],collections.Counter(t['dtype'] for t in h.values()),flush=True)
 return {k:np.frombuffer(raw,dict(F16='<f2',F32='<f4',BF16='<u2')[v['dtype']],int(np.prod(v['shape'])),8+n+v['data_offsets'][0]).reshape(v['shape']) for k,v in h.items()}
a,b=map(fetch,sources)
print(len(a.keys()&b.keys()),flush=True)
import os,time
def fp(x):
 return (x.astype('u4')<<16).view('f4') if x.dtype==np.uint16 else x.astype('f4')
keys=sorted(k[:-6] for k in a.keys()|b.keys() if k.endswith('.alpha'))
out={};energy=0.;lost=0.
for k in keys:
 D=[];U=[]
 for data,w in [(a,.65),(b,.35)]:
  if k+'.alpha' not in data:continue
  down=fp(data[k+'.lora_down.weight']);up=fp(data[k+'.lora_up.weight'])
  r=down.shape[0]
  assert up.size==up.shape[0]*r
  U.append(up.reshape(-1,r)*(w*float(fp(data[k+'.alpha']).item())/r))
  D.append(down.reshape(r,-1))
 q,r1=np.linalg.qr(np.concatenate(U,1));p,r2=np.linalg.qr(np.concatenate(D).T)
 u,s,v=np.linalg.svd(r1@r2.T,full_matrices=False)
 n=min(20,len(s));root=np.sqrt(s[:n])
 up2=(q@u[:,:n])*root
 dn2=(p@v[:n].T*root).T
 out[k+'.alpha']=np.array(n,dtype='<f2')
 out[k+'.lora_up.weight']=up2.reshape(up.shape[0],n,*up.shape[2:]).astype('<f2')
 out[k+'.lora_down.weight']=dn2.reshape(n,*down.shape[1:]).astype('<f2')
 energy+=float(s@s);lost+=float(s[n:]@s[n:])
print('done',len(keys),sum(x.nbytes for x in out.values()),1-lost/energy,flush=True)
name='adapter.safetensors'
print('unique', [k for k in keys if k+'.alpha' not in a][:4],[k for k in keys if k+'.alpha' not in b][:4])
h={'__metadata__':{'ss_base_model_version':'sdxl_base_v1-0','ss_network_module':'networks.lora','ss_network_dim':'20','ss_network_alpha':'20','recipe':'Hentai Studio Quality (Illustrious) 0.65 + Smooth Booster v3 (Illustrious) 0.35; per-module truncated SVD; experimental','source_a_sha256':sources[0][1],'source_b_sha256':sources[1][1],'format':'pt'}}
i=0
for k,x in out.items():
 assert np.isfinite(x).all()
 h[k]=dict(dtype='F16',shape=list(x.shape),data_offsets=[i,i+x.nbytes]);i+=x.nbytes
header=json.dumps(h,separators=(',',':')).encode();header+=b' '*(-len(header)%8)
with open(name,'wb') as f:
 f.write(len(header).to_bytes(8,'little')+header)
 for x in out.values():f.write(x.tobytes())
with open(name,'rb') as f:
 assert json.loads(f.read(int.from_bytes(f.read(8),'little')))==h
 for x in out.values():assert f.read(x.nbytes)==x.tobytes()
 assert not f.read()
print(hashlib.sha256(open(name,'rb').read()).hexdigest())
