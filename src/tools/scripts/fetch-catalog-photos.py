"""Restore pinned, licensed photo assets; never silently replace a changed remote image."""
import hashlib,json,re,urllib.request
from pathlib import Path
from urllib.parse import urlsplit

ROOT=Path(__file__).resolve().parents[3]
manifest=json.loads((ROOT/'src/tools/content/reference-photos.json').read_text(encoding='utf-8'))
destination=ROOT/'src/main/resources/static/images/photos'
destination.mkdir(parents=True,exist_ok=True)
for key,asset in manifest['assets'].items():
    name=asset['fileName']
    if not re.fullmatch(r'food_[a-z_]+\.(jpg|png|webp)',name):raise ValueError('Unsafe photo filename')
    target=destination/name
    if target.exists() and hashlib.sha256(target.read_bytes()).hexdigest()==asset['sha256']:continue
    url=urlsplit(asset['downloadUrl'])
    if url.scheme!='https' or url.hostname not in {'thumb.wikimedia.org','upload.wikimedia.org'}:raise ValueError('Untrusted photo URL')
    request=urllib.request.Request(asset['downloadUrl'],headers={'User-Agent':'FoodManagerCatalog/1.0 (local educational application)'})
    with urllib.request.urlopen(request,timeout=30) as response:
        data=response.read(8*1024*1024+1)
        if response.headers.get_content_type() not in {'image/jpeg','image/png','image/webp'}:raise ValueError('Unexpected photo type')
    if len(data)>8*1024*1024 or hashlib.sha256(data).hexdigest()!=asset['sha256']:raise ValueError('Photo changed: '+key)
    temporary=target.with_suffix(target.suffix+'.partial')
    temporary.write_bytes(data);temporary.replace(target)
(destination/'credits.json').write_text(json.dumps(manifest,ensure_ascii=False,indent=2),encoding='utf-8')
print('Verified',len(manifest['assets']),'pinned photo assets')
