"""Cross-check HTML input rows against independently extracted primary PDF text."""
from pathlib import Path
import sys, json, re, hashlib
root=Path(__file__).resolve().parents[3]
sys.path.insert(0,str(root/'.cache/catalog-python'))
from pypdf import PdfReader

data=root/'.cache/catalog-sources'
provenance=json.loads((root/'src/tools/content/provenance.json').read_text(encoding='utf-8'))
pdf=data/'recipes-official.pdf'
digest=hashlib.sha256(pdf.read_bytes()).hexdigest()
if digest!=provenance['recipePrimaryPdfSha256']:
    raise SystemExit('Primary PDF checksum differs from the catalog provenance.')
text='\n'.join(page.extract_text() or '' for page in PdfReader(pdf).pages)
cards=json.loads((data/'cards.json').read_text(encoding='utf-8'))
def normalize(value):
    return re.sub(r'\s+','',value.lower().replace('ё','е').replace('\u00ad',''))
checked=0
issues=[]
for key,component in provenance['components'].items():
    number=component['techCards'][0]
    match=re.search(r'КАРТА\s+N\s*'+re.escape(number)+r'(?![\d.а-я])',text)
    if not match:
        issues.append({'component':key,'error':'Primary card not found'})
        continue
    section=text[match.end():]
    end=re.search(r'КАРТА\s+N',section)
    section=normalize(section[:end.start()] if end else section)
    card=next(c for c in cards if c['card'].endswith(' N '+number))
    for index,row in enumerate(card['ingredients'][2:],start=2):
        if normalize(''.join(row)) in section:
            checked+=1
        else:
            issues.append({'component':key,'card':number,'rowIndex':index,'error':'Exact primary row match missing'})
report={'status':'PRIMARY_TABLES_MATCH' if not issues else 'REVIEW_REQUIRED',
        'primaryPdfSha256':digest,
        'htmlSha256':hashlib.sha256((data/'recipes.html').read_bytes()).hexdigest(),
        'componentsChecked':len(provenance['components']),'rowsMatched':checked,'issues':issues,
        'scope':'Input product labels and all age-column quantities/yields; whitespace and yo/e normalized. Does not verify cooking results, manufacturer labels, prices or clinical suitability.'}
(root/'src/tools/content/source-checks.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8')
print(f'Primary PDF check: {checked} rows matched, {len(issues)} issues.')
if issues:
    raise SystemExit(1)
