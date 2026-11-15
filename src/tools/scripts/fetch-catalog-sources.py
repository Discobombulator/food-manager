"""Acquire the exact public inputs used by the reference catalog; never disable TLS checks."""
from pathlib import Path
import hashlib
import json
import urllib.request
import zipfile

root = Path(__file__).resolve().parents[3] / '.cache/catalog-sources'
root.mkdir(parents=True, exist_ok=True)
sources = [
    ('usda-sr.zip', 'https://fdc.nal.usda.gov/fdc-datasets/FoodData_Central_sr_legacy_food_csv_2018-04.zip',
     'b80817294b8850530aaedf2e515c02593b1824f763a0ff356e5c2081643e6fd0'),
    ('recipes-official.pdf', 'https://shkolagordino-r43.gosweb.gosuslugi.ru/netcat_files/47/2859/10._MR_2.4.0162_19.2.4._Gigiena_detej_i_misya_ogranicheniyami_v_pitanii.pdf',
     '84906db199c0b38309d5ce445d8036de7b7bd52a229a3ec1dfb943bd19257bb8'),
    ('recipes.html', 'https://meganorm.ru/mega_doc/dop1/8/spravochnaya_informatsiya_sanitarno-epidemiologicheskoe/2/mr_2_4_0162-19_2_4_gigiena_detey_i_podrostkov_osobennosti.html',
     '6ab9ca3f080dbfbbdcfa1221aa56a1d05b7b3dec2858782bbc50e4ce9b4e071c'),
]
price_references=Path(__file__).resolve().parents[3]/'src/tools/content/reference-prices.json'
if price_references.exists():
    contract=json.loads(price_references.read_text(encoding='utf-8'))['contract']
    sources.append(('prices-contract.pdf',contract['url'],contract['sha256']))
for name, url, expected in sources:
    target = root / name
    if target.exists():
        data = target.read_bytes()
    else:
        request = urllib.request.Request(url, headers={'User-Agent': 'FoodManager-ReferenceCatalog/1.0'})
        with urllib.request.urlopen(request, timeout=45) as response:
            data = response.read(30_000_001)
        if len(data) > 30_000_000:
            raise SystemExit(f'{name}: source exceeds 30 MB')
    if hashlib.sha256(data).hexdigest() != expected:
        raise SystemExit(f'{name}: SHA-256 changed. Review the new source independently; do not silently update the expected hash.')
    if not target.exists():
        target.write_bytes(data)
    print(f'{name}: verified SHA-256')

destination = (root / 'usda').resolve()
destination.mkdir(exist_ok=True)
with zipfile.ZipFile(root / 'usda-sr.zip') as archive:
    if sum(entry.file_size for entry in archive.infolist()) > 300_000_000:
        raise SystemExit('USDA archive exceeds 300 MB uncompressed')
    for entry in archive.infolist():
        resolved = (destination / entry.filename).resolve()
        if not resolved.is_relative_to(destination):
            raise SystemExit('Unsafe archive entry')
    archive.extractall(destination)
print('Exact source inputs are ready. Run inspect-recipe-source.py, then build-reference-catalog.py.')
