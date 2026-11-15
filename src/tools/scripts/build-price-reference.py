"""Normalize cited historical/public price observations; keep conversion assumptions explicit."""
from pathlib import Path
from decimal import Decimal, ROUND_HALF_UP
from pypdf import PdfReader
import json, re, hashlib

ROOT=Path(__file__).resolve().parents[3]
PDF=ROOT/'.cache/catalog-sources/prices-contract.pdf'
EXPECTED='5254b55b177ffb41501268715d6f2db85e50c6693d903c7f6bf455f6952d9545'
URL='https://mdoy.pro/pict/ds_121/%D0%9D%D0%BE%D0%B2%D0%B0%D1%8F%20%D0%BF%D0%B0%D0%BF%D0%BA%D0%B0%2025-26/%D0%BD%D0%BE%D0%B2%D0%B0%D1%8F%20%D0%BF%D0%B0%D0%BF%D0%BA%D0%B0/%D0%94%D0%A1%2093%20%D0%B4%D0%BE%D0%B3.%20143-44%20%281%29.pdf'
assert hashlib.sha256(PDF.read_bytes()).hexdigest()==EXPECTED,'Unexpected price source PDF'
reader=PdfReader(PDF)
rows={}
for page_index in range(11,15):
    text=reader.pages[page_index].extract_text() or ''
    for line in text.splitlines():
        match=re.fullmatch(r'\s*(\d{1,2})\s+(.+?)\s+(кг|л|шт)\s+([\d ]+,\d{2})\s*',line)
        if match:
            index,name,unit,price=match.groups()
            rows[int(index)]={'sourceProduct':name,'sourceUnit':unit,'sourcePrice':price.replace(' ','').replace(',','.'),'page':page_index+1,'row':int(index)}
mapping={'salt':50,'milk':30,'butter':29,'sunflower':28,'cheese':52,'flour':34,'egg':63,'millet':42,'buckwheat':23,'rice':43,'cottage':53,'yogurt':13,'sourcream':48,'beef':5,'pollock':57,'potato':17,'carrot':33,'cabbage':15,'tomato':54,'cucumber':37,'onion':27,'beet':46,'peas':7,'apple':61,'apple_peeled':61,'banana':1,'pear':8}
prices={}
for code,index in mapping.items():
    record=dict(rows[index]);price=Decimal(record['sourcePrice'])
    record.update(sourceKind='HISTORICAL_CATEGORY_REFERENCE',sourceUrl=URL,sourceDate='2026-02-02',observedDate='2026-11-12')
    if record['sourceUnit']=='кг':
        value=price/10
        conversion='RUB/кг ÷ 10; без поправки на очистку, заливку, фасовку и отходы.'
    elif code=='sunflower':
        value=price/Decimal('9.2')
        conversion='RUB/л ÷ 9,2. Редакционное допущение плотности масла 0,92 г/мл; фактическую массу упаковки проверить.'
    elif code=='egg':
        value=price*2
        conversion='RUB/шт × 2. Допущение съедобной массы яйца 50 г для расчёта; цена не учитывает различия категорий и скорлупу.'
    else:
        raise ValueError(code)
    record.update(price100g=str(value.quantize(Decimal('.0001'),ROUND_HALF_UP)),conversion=conversion)
    prices[code]=record

# Facts observed on the retailer's public product pages, not a live regional shopping cart.
for code,title,value,url in [
    ('cauliflower','Капуста цветная','335','https://vkusvill.ru/goods/kapusta-tsvetnaya-626/'),
    ('orange','Апельсины','210','https://vkusvill.ru/goods/apelsiny-729/'),
    ('grapes','Виноград Кишмиш, Турция','198','https://vkusvill.ru/goods/vinograd-kishmish-114616/')]:
    prices[code]={'sourceKind':'PUBLIC_RETAIL_REFERENCE','sourceProduct':title,'sourcePrice':value,'sourceUnit':'кг','sourceUrl':url,'observedDate':'2026-11-12','price100g':str((Decimal(value)/10).quantize(Decimal('.0001'))),'conversion':'RUB/кг ÷ 10; без поправки на очистку и отходы. Регион и адрес не выбраны, доступность не подтверждена. Для цветной капусты взята полная цена без скидки по карте.'}
prices['water']={'sourceKind':'EXPLICIT_MODEL_ASSUMPTION','sourceProduct':'Вода для приготовления','sourcePrice':'0','sourceUnit':'модель','price100g':'0.0000','conversion':'Стоимость водопроводной воды намеренно исключена из бюджета; это не отсутствующая цена и не цена бутилированной воды.'}
document={'schemaVersion':1,'effectiveAt':'2026-11-12T10:50:00Z','scope':'Исторические закупочные категории и три наблюдения публичной витрины. Не актуальный розничный прайс Екатеринбурга; стоимость ориентировочная, потери и фасовка не учтены.','contract':{'url':URL,'sha256':EXPECTED,'date':'2026-02-02','number':'143/44','priceTablePages':[12,13,14,15]},'contractRowsMatched':len(set(mapping.values())),'ingredientMappingsToContract':len(mapping),'prices':prices}
(ROOT/'src/tools/content/reference-prices.json').write_text(json.dumps(document,ensure_ascii=False,indent=2),encoding='utf-8')
print('Normalized',len(prices),'price references;',len(set(mapping.values())),'distinct contract rows; conversion assumptions retained.')
