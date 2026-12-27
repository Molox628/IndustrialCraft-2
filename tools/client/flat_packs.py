"""Generate two temporary local probe packs, initially disabled."""
from pathlib import Path
import zlib,struct,json,zipfile
import sys
water=sys.argv[2:]==["--water"]
if len(sys.argv)!=2 and not water: raise SystemExit('Specify an empty directory for the two test packs')
dest=Path(sys.argv[1])
dest.mkdir(exist_ok=True)
def chunk(name,data):
 return struct.pack('>I',len(data))+name+data+struct.pack('>I',zlib.crc32(name+data))
png=b'\x89PNG\r\n\x1a\n'+chunk(b'IHDR',struct.pack('>IIBBBBB',16,16,8,6,0,0,0))
png+=chunk(b'IDAT',zlib.compress((b'\0'+bytes([192,27,222,129])*16)*16))+chunk(b'IEND',b'')
for kind,path,data in [('png','ic2/textures/item/lapis_dust.png',png),('atlas','minecraft/atlases/items.json',b'{"sources":[]}')]:
 with zipfile.ZipFile(dest/f'flat-{kind}.zip','x') as archive:
  archive.writestr('pack.mcmeta',json.dumps({'pack':{'description':'IC2 flat test '+kind,'min_format':104,'max_format':104}}))
  archive.writestr('assets/'+path,data)
  if water:
   if kind=="png":
    archive.writestr("assets/minecraft/textures/block/water_still.png",png)
    archive.writestr("assets/minecraft/textures/block/water_still.png.mcmeta",b'{}')
   else:
    archive.writestr("assets/minecraft/atlases/blocks.json",data)
