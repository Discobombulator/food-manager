"""Inspect public regulatory recipe tables; does not publish or infer missing values."""
from pathlib import Path
import sys, json, re
sys.path.insert(0, str(Path('.cache/catalog-python').resolve()))
from bs4 import BeautifulSoup
sys.stdout.reconfigure(encoding='utf-8')
soup=BeautifulSoup(Path('.cache/catalog-sources/recipes.html').read_text(encoding='utf-8'),'html.parser')
cards=[]
for heading in soup.find_all(string=lambda s:s and 'ТЕХНОЛОГИЧЕСКАЯ КАРТА N ' in s):
    h=heading.parent
    name=h.find_next(string=lambda s:s and 'Наименование' in s and 'блюд' in s and ':' in s)
    if not name:continue
    ingredients=h.find_next('table')
    nutrition=ingredients.find_next('table') if ingredients else None
    def rows(table):return [[c.get_text(' ',strip=True) for c in tr.find_all(['td','th'],recursive=False)] for tr in table.find_all('tr')] if table else []
    instructions=[]
    if ingredients and nutrition:
        for node in ingredients.find_all_next(['div','table']):
            if node is nutrition:break
            if node.name=='div' and not node.find_parent('table'):
                text=node.get_text(' ',strip=True)
                if 'Технология приготовления' in text:instructions.append(text)
    cards.append({'card':h.get_text(' ',strip=True),'anchor':h.find('a').get('id') if h.find('a') else None,
                  'name':re.sub(r'^Наименование[^:]+:\s*','',str(name)).strip(),
                  'ingredients':rows(ingredients),'nutrition':rows(nutrition),'instructions':instructions})
Path('.cache/catalog-sources/cards.json').write_text(json.dumps(cards,ensure_ascii=False,indent=2),encoding='utf-8')
print('Cards:',len(cards),'unique names:',len({c['name'] for c in cards}))
for c in cards[:3]:print(json.dumps(c,ensure_ascii=False,indent=2))
