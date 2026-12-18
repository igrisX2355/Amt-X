import socket,threading,subprocess,struct,pathlib,hashlib,json,time,tempfile,os,shutil,argparse
ROOT=pathlib.Path(__file__).resolve().parents[3]/'build/fastboot-tcp-audit'
FASTBOOT=shutil.which('fastboot')
class Peer:
 def __init__(self,maxdownload=65536,infos=0,faildownload=False,failflash=False):
  self.maxdownload=maxdownload;self.infos=infos;self.faildownload=faildownload;self.failflash=failflash
  self.server=socket.socket();self.server.bind(('127.0.0.1',0));self.server.listen(1);self.server.settimeout(15);self.port=self.server.getsockname()[1]
  self.commands=[];self.downloads=[];self.payloads=[];self.error=None;self.rejection_sent=False;self.thread=threading.Thread(target=self.run,daemon=True)
 def exact(self,n,command_boundary=False):
  b=bytearray()
  while len(b)<n:
   try:x=self.client.recv(min(n-len(b),65536))
   except ConnectionResetError:
    # Windows Fastboot may reset TCP after consuming an intentional FAIL.
    # Only a complete response followed by an empty command boundary is valid.
    if command_boundary and not b and self.rejection_sent:raise EOFError()
    raise
   if not x:
    if command_boundary and not b:raise EOFError()
    raise ConnectionError(f'truncated frame: expected {n} bytes, received {len(b)}')
   b.extend(x)
  return bytes(b)
 def frame(self,b):self.client.sendall(struct.pack('>Q',len(b))+b)
 def run(self):
  try:
   self.client,_=self.server.accept();self.client.settimeout(15)
   with self.client:
    assert self.exact(4)==b'FB01';self.client.sendall(b'FB01')
    receiving=0;total=0;digest=None;prefix=bytearray();payload=bytearray()
    while True:
     n=struct.unpack('>Q',self.exact(8,command_boundary=not receiving))[0]
     assert n<=32*1024*1024,('peer bound',n)
     if receiving:
      assert n<=receiving
      left=n
      while left:
       data=self.exact(min(left,65536));payload.extend(data);digest.update(data);prefix.extend(data[:max(0,64-len(prefix))]);left-=len(data)
      receiving-=n
      if receiving==0:
       self.payloads.append(bytes(payload));self.downloads.append({'length':total,'sha256':digest.hexdigest(),'prefix':bytes(prefix).hex()})
       self.frame(b'FAILdownload rejected' if self.faildownload else b'OKAY')
       self.rejection_sent=self.faildownload
      continue
     cmd=self.exact(n).decode();self.commands.append(cmd)
     assert not self.rejection_sent,'command received after terminal FAIL'
     if cmd.startswith('getvar:'):
      v=cmd[7:]
      value={'max-download-size':f'0x{self.maxdownload:x}','has-slot:boot':'no','partition-type:boot':'raw','is-logical:boot':'no','is-userspace':'no','partition-size:boot':'0x400000000','slot-count':'0','product':'audit-device'}.get(v)
      self.frame(b'FAILunknown variable' if value is None else b'OKAY'+value.encode())
     elif cmd.startswith('download:'):
      total=receiving=int(cmd[9:],16);assert receiving>0
      digest=hashlib.sha256();prefix=bytearray();payload=bytearray();self.frame(f'DATA{total:08x}'.encode())
     elif cmd=='flash:boot':
      for i in range(self.infos):self.frame(f'INFOstage{i}'.encode())
      self.frame(b'FAILflash rejected' if self.failflash else b'OKAY')
      self.rejection_sent=self.failflash
     else:self.frame(b'FAILunsupported command')
  except EOFError:pass
  except Exception as e:self.error=repr(e)
  finally:self.server.close()
 def execute(self,image):
  self.thread.start();started=time.monotonic()
  try:r=subprocess.run([FASTBOOT,'-s',f'tcp:127.0.0.1:{self.port}','flash','boot',str(image)],capture_output=True,text=True,timeout=20)
  finally:
   self.thread.join(17)
   if self.thread.is_alive():raise RuntimeError('loopback peer did not finish within its socket timeout')
  return {'exit':r.returncode,'stdout':r.stdout,'stderr':r.stderr,'elapsedSeconds':round(time.monotonic()-started,3),'commands':self.commands,'downloads':self.downloads,'peerError':self.error}
def sparse_image(path,rawbytes=131072,expanded=8*1024**3):
 block=4096;assert rawbytes%block==0 and expanded%block==0
 header=struct.pack('<IHHHHIIII',0xed26ff3a,1,0,28,12,block,expanded//block,2,0)
 raw=bytes((i*29+7)%256 for i in range(rawbytes))
 path.write_bytes(header+struct.pack('<HHII',0xcac1,0,rawbytes//block,12+rawbytes)+raw+struct.pack('<HHII',0xcac3,0,(expanded-rawbytes)//block,12))
 return raw
checks=0

def check(b,m):
 global checks
 checks+=1
 if not b:raise AssertionError(m)
def apply_sparse(payloads,expected,logical_size):
 reconstructed=bytearray(len(expected));written=bytearray(len(expected));extents=[]
 for payload in payloads:
  magic,major,minor,fh,ch,block,totalblocks,count,checksum=struct.unpack_from('<IHHHHIIII',payload)
  check(magic==0xed26ff3a and major==1,'sparse version')
  check(totalblocks*block==logical_size,'expanded logical geometry')
  offset=fh;position=0
  for _ in range(count):
   tag,reserved,blocks,size=struct.unpack_from('<HHII',payload,offset)
   sizebytes=blocks*block;data=payload[offset+ch:offset+size]
   if tag==0xcac1:
    check(len(data)==sizebytes,'RAW chunk size')
    end=position+sizebytes;check(end<=len(expected),'raw extent beyond expected data')
    check(not any(written[position:end]),'resparse chunks overlap writable extents')
    reconstructed[position:end]=data;written[position:end]=bytes([1])*sizebytes;extents.append([position,end])
   elif tag==0xcac3:check(not data,'DONTCARE payload')
   elif tag==0xcac4:check(len(data)==4,'CRC32 size')
   else:raise AssertionError('unhandled sparse tag '+hex(tag))
   position+=sizebytes;offset+=size
  check(offset==len(payload),'exact encoded framing')
  check(position==logical_size,'expanded block coverage')
 check(all(written),'all expected RAW bytes represented')
 check(reconstructed==expected,'independent reconstructed bytes')
 return extents

def main():
 global ROOT,FASTBOOT
 parser=argparse.ArgumentParser(description="Local loopback TCP peer: no USB or physical device access")
 parser.add_argument('--fastboot',default=FASTBOOT)
 parser.add_argument('--report-dir',type=pathlib.Path,default=ROOT)
 args=parser.parse_args();FASTBOOT=args.fastboot;ROOT=args.report_dir.resolve()
 if not FASTBOOT:parser.error('Pass installed Fastboot via --fastboot or PATH')
 ROOT.mkdir(parents=True,exist_ok=True)
 results={'binary':{'path':FASTBOOT,'sha256':hashlib.sha256(pathlib.Path(FASTBOOT).read_bytes()).hexdigest(),'version':subprocess.check_output([FASTBOOT,'--version'],text=True,timeout=10)},'cases':{}}
 with tempfile.TemporaryDirectory(prefix='fixtures-',dir=ROOT) as tmp:
  p=pathlib.Path(tmp);raw=p/'raw.img';raw.write_bytes(bytes((i*31+13)%256 for i in range(256*1024)))
  sparse=p/'expanded8GiB.sparse';sparse_expected=sparse_image(sparse)
  for name,image,options in [('raw-limit64KiB',raw,{}),('sparse8GiB-limit64KiB',sparse,{}),('raw64INFO',raw,{'maxdownload':1024*1024,'infos':64}),('raw129INFO',raw,{'maxdownload':1024*1024,'infos':129}),('download-FAIL',raw,{'maxdownload':1024*1024,'faildownload':True}),('flash-FAIL',raw,{'maxdownload':1024*1024,'failflash':True})]:
   peer=Peer(**options);result=peer.execute(image);results['cases'][name]=result;print(name,json.dumps(result))
   check(result['peerError'] is None,'peer error '+name)
   if 'FAIL' in name:
    check(peer.rejection_sent,'intentional rejection sent '+name)
    check(peer.payloads==[raw.read_bytes()],'complete exact payload before rejection '+name)
    check(('download rejected' if name=='download-FAIL' else 'flash rejected') in result['stdout']+result['stderr'],'intended failure reported '+name)
    check(result['exit']!=0,'failure reported '+name)
    if name=='download-FAIL':check('flash:boot' not in result['commands'],'no flash after failed download')
   else:
    check(result['exit']==0,'success '+name)
    check('getvar:max-download-size' in result['commands'],'queries target max '+name)
    if 'limit64KiB' in name:
     check(len(result['downloads'])>1,'resparse multiple '+name)
     check(all(x['length']<=65536 for x in result['downloads']),'download bounds '+name)
     check(all(x['prefix'].startswith('3aff26ed') for x in result['downloads']),'sparse chunk headers '+name)
     result['reconstructedRawExtents']=apply_sparse(peer.payloads,raw.read_bytes() if image==raw else sparse_expected,262144 if image==raw else 8*1024**3)
  results['checks']=checks;(ROOT/'results.json').write_text(json.dumps(results,indent=2));print('checks',checks)
if __name__=='__main__':main()
