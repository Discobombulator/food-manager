"""Read-only checks of source nutrients, recipe arithmetic and photo integrity.

This reviews reference commodities, not manufacturer labels or cooking trials.
"""
import csv,hashlib,json,re
from datetime import datetime,timezone
from decimal import Decimal,ROUND_HALF_UP
from pathlib import Path

ROOT=Path(__file__).resolve().parents[3]
document=json.loads((ROOT/'src/main/resources/catalog/reference-100.json').read_text(encoding='utf-8'),parse_float=Decimal)
products={i['code']:i for i in document['ingredients']}
assert len(products)==30
expected={code:{} for code in ['water','salt','oil','ref_millet','buckwheat','rice','ref_beef','ref_potato','carrot','ref_cabbage','tomato','cucumber','onion','ref_beet','ref_cauliflower','ref_peas','apple','ref_apple_peeled','banana','ref_orange','ref_pear','ref_grapes']}
expected.update({code:{'MILK':'CONTAINS'} for code in ['ref_milk','ref_butter','ref_cheese','ref_cottage','ref_yogurt']})
expected.update({'ref_flour':{'GLUTEN':'CONTAINS'},'egg':{'EGGS':'CONTAINS'},'ref_pollock':{'FISH':'CONTAINS'}})
assert products.keys()==expected.keys()
ids={code:int(re.search(r'FDC (\d+):',i['source']).group(1)) for code,i in products.items()}
directory=next((ROOT/'.cache/catalog-sources/usda').glob('*/food.csv')).parent
foods={int(r['fdc_id']):r['description'] for r in csv.DictReader((directory/'food.csv').open(encoding='utf-8')) if int(r['fdc_id']) in ids.values()}
nutrients={}
fields={'kcal':'1008','protein':'1003','fat':'1004','carbs':'1005'}
for row in csv.DictReader((directory/'food_nutrient.csv').open(encoding='utf-8')):
    if int(row['fdc_id']) in ids.values() and row['nutrient_id'] in fields.values():nutrients[int(row['fdc_id']),row['nutrient_id']]=Decimal(row['amount'])
for code,product in products.items():
    assert product['allergenReviewed'] and product['allergens']==expected[code],code
    assert foods[ids[code]] in product['source'],code
    assert Decimal(product['price100g'])>0 or code=='water'
    for field,nutrient in fields.items():assert Decimal(product[field])==nutrients[ids[code],nutrient].quantize(Decimal('.0001')), (code,field)
recipes=document['dishes'];assert len(recipes)==len({r['code'] for r in recipes})==len({r['name'] for r in recipes})==100
for recipe in recipes:
    assert 0<Decimal(recipe['yieldGrams']) and 1<=Decimal(recipe['portionGrams'])<=2000
    assert recipe['steps'] and recipe['nutritionBasis'] and recipe['imageSource'] and recipe['imageLicense']
    for amount in recipe['ingredients']:assert amount['ingredient'] in products and Decimal(amount['grams'])>0
    for field in fields:
        value=sum(Decimal(products[a['ingredient']][field])*Decimal(a['grams']) for a in recipe['ingredients'])/Decimal(recipe['yieldGrams'])
        assert Decimal(recipe[field])==value.quantize(Decimal('.0001'),rounding=ROUND_HALF_UP),(recipe['code'],field)
counts={meal:sum(meal in r['mealTypes'] for r in recipes) for meal in ['BREAKFAST','LUNCH','SNACK','DINNER']}
assert min(counts.values())>=20
photos=json.loads((ROOT/'src/tools/content/reference-photos.json').read_text(encoding='utf-8'))['assets']
assert {r['imagePath'] for r in recipes}=={a['path'] for a in photos.values()}
for asset in photos.values():
    assert asset['author'] and asset['license'] and asset['sourcePage'].startswith('https://commons.wikimedia.org/')
    assert not asset['licenseUrl'] or asset['licenseUrl'].startswith('https://')
    assert hashlib.sha256((ROOT/'src/main/resources/static'/asset['path'].lstrip('/')).read_bytes()).hexdigest()==asset['sha256']
report={'checkedAtUtc':datetime.now(timezone.utc).isoformat(),'scope':'Reference commodity definitions and arithmetic; not manufacturer-specific trace allergens or physical cooking yields','recipes':100,'ingredients':30,'sourceNutrientValuesChecked':120,'recipeNutrientValuesChecked':400,'allergenReferenceGroupsChecked':30,'mealTypeCounts':counts,'licensedPhotoFilesChecked':len(photos),'supplierTraceAllergensVerified':False,'cookingLossesModeled':False,'errors':0}
(ROOT/'src/tools/content/reference-quality-report.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8')
lines=['# Проверка справочного контента','','Проверены определения 30 справочных продуктов, 120 значений КБЖУ по исходному USDA CSV и 400 расчётных показателей 100 блюд. Нормативные массы и выходы 16 базовых карт отдельно сверены с первичным PDF: 94 строки, src/tools/content/source-checks.json. Никакие КБЖУ не выводились по фотографии.','','Сфера проверки — справочные товарные определения. Марки и партии не заданы, производственные следы аллергенов и фактический выход при готовке не подтверждались. allergenReviewed=true относится к проверке перечисленной справочной группы, не к гарантии отсутствия любых аллергенов. Пустая группа не подтверждает отсутствие производственных следов. Это ограничение показано пользователю.','','| Код | Продукт | USDA FDC | Обязательная группа в справочном определении |','|---|---|---:|---|']
for code,p in products.items():lines.append('| '+code+' | '+p['name']+' | '+str(ids[code])+' | '+(', '.join(expected[code]) or 'нет в выбранном определении')+' |')
lines+=['','Исходные описания и URL находятся в source каждого ингредиента reference-100.json. Повтор проверки: python src/tools/scripts/verify-reference-content.py после получения закреплённого USDA-архива. Результат: src/tools/content/reference-quality-report.json. Цены имеют отдельные первичные основания и допущения в catalog-prices.md; изображения — image-credits.md.']
(ROOT/'docs').mkdir(exist_ok=True)
(ROOT/'docs/content-review.md').write_text('\n'.join(lines)+'\n',encoding='utf-8')
print(json.dumps(report,ensure_ascii=False))
