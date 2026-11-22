"""Build 100 editable reference recipes from explicit public data and editorial combinations.

No numbers are represented as laboratory measurements. Supplier trace-allergen gaps
and historical/category price assumptions remain disclosed; demonstration stays true.
Inputs are downloaded separately; output JSON is consumed by the existing strict importer.
"""
from pathlib import Path
from decimal import Decimal, ROUND_HALF_UP
import csv, json, hashlib, itertools, re

D=Decimal
ROOT=Path(__file__).resolve().parents[3]
DATA=ROOT/'.cache/catalog-sources'
USDA=next((DATA/'usda').glob('*/food.csv')).parent
food={int(r['fdc_id']):r for r in csv.DictReader((USDA/'food.csv').open(encoding='utf-8'))}
nutrition={}
for row in csv.DictReader((USDA/'food_nutrient.csv').open(encoding='utf-8')):
    if row['nutrient_id'] in ['1008','1003','1004','1005']:
        nutrition.setdefault(int(row['fdc_id']),{})[row['nutrient_id']]=D(row['amount'])
SOURCE='https://fdc.nal.usda.gov/download-datasets/'
TECH='https://meganorm.ru/mega_doc/dop1/8/spravochnaya_informatsiya_sanitarno-epidemiologicheskoe/2/mr_2_4_0162-19_2_4_gigiena_detey_i_podrostkov_osobennosti.html'
PRIMARY='https://shkolagordino-r43.gosweb.gosuslugi.ru/netcat_files/47/2859/10._MR_2.4.0162_19.2.4._Gigiena_detej_i_misya_ogranicheniyami_v_pitanii.pdf'

# code, exact USDA FDC record, Russian description and reference allergen groups.
DEFINITIONS=[
 ('water',174158,'Вода питьевая',{}),
 ('salt',173468,'Соль поваренная',{}),
 ('milk',172217,'Молоко цельное, справочная жирность 3,25%',{'MILK':'CONTAINS'}),
 ('butter',173430,'Масло сливочное без соли, справочная жирность 81%',{'MILK':'CONTAINS'}),
 ('sunflower',171025,'Масло подсолнечное рафинированное',{}),
 ('cheese',171241,'Сыр гауда',{'MILK':'CONTAINS'}),
 ('flour',168936,'Мука пшеничная универсальная',{'GLUTEN':'CONTAINS'}),
 ('egg',171287,'Яйцо куриное, съедобная часть без скорлупы',{'EGGS':'CONTAINS'}),
 ('millet',169702,'Пшено сухое',{}),
 ('buckwheat',170685,'Крупа гречневая обжаренная, сухая',{}),
 ('rice',169756,'Рис белый длиннозёрный, сухой',{}),
 ('cottage',172179,'Творог зернёный сливочный, справочная жирность 4,3%',{'MILK':'CONTAINS'}),
 ('yogurt',171284,'Йогурт натуральный из цельного молока',{'MILK':'CONTAINS'}),
 ('sourcream',171257,'Сметана, справочная жирность 19,4%',{'MILK':'CONTAINS'}),
 ('beef',171796,'Говядина для фарша, справочная жирность 15%',{}),
 ('pollock',173725,'Минтай сырой: филе без кожи и костей',{'FISH':'CONTAINS'}),
 ('potato',170026,'Картофель сырой, съедобная часть',{}),
 ('carrot',170393,'Морковь сырая, съедобная часть',{}),
 ('cabbage',169975,'Капуста белокочанная сырая',{}),
 ('tomato',170457,'Помидоры свежие',{}),
 ('cucumber',168409,'Огурцы свежие с кожицей',{}),
 ('onion',170000,'Лук репчатый сырой, очищенный',{}),
 ('beet',169145,'Свёкла сырая, съедобная часть',{}),
 ('cauliflower',169986,'Капуста цветная сырая',{}),
 ('peas',170104,'Горошек консервированный без соли, без заливки: горох и вода',{}),
 ('apple',171688,'Яблоко свежее с кожицей, без сердцевины',{}),
 ('apple_peeled',171689,'Яблоко свежее без кожицы и сердцевины',{}),
 ('banana',173944,'Банан свежий, без кожуры',{}),
 ('orange',169097,'Апельсин свежий, съедобная мякоть',{}),
 ('pear',169118,'Груша свежая, съедобная часть',{}),
 ('grapes',174683,'Виноград свежий, без веточек',{}),
]
PRICE_REFERENCES=json.loads((ROOT/'src/tools/content/reference-prices.json').read_text(encoding='utf-8'))
def price_source(record):
    if record['sourceKind']=='EXPLICIT_MODEL_ASSUMPTION':return record['conversion']
    if record['sourceKind']=='HISTORICAL_CATEGORY_REFERENCE':
        label=f"Справочный ориентир: договор 143/44 от 02.02.2026, стр. {record['page']}, поз. {record['row']}: {record['sourceProduct']}, {record['sourcePrice']} RUB/{record['sourceUnit']}. Не текущая розничная цена. "
    else:
        label=f"Публичная витрина, прочитана 12.11.2026: {record['sourceProduct']}, {record['sourcePrice']} RUB/{record['sourceUnit']}. Не онлайн-корзина и не гарантия цены по вашему адресу. "
    return label+record['conversion']+' Цена относится к товарной категории; КБЖУ — отдельный справочник USDA, конкретная марка/жирность не подтверждаются ценой. '+record['sourceUrl']
products={}
CANONICAL={'water':'water','salt':'salt','sunflower':'oil','rice':'rice','egg':'egg','buckwheat':'buckwheat','tomato':'tomato','cucumber':'cucumber','onion':'onion','carrot':'carrot','apple':'apple','banana':'banana'}
for code,fdc_id,name,allergens in DEFINITIONS:
    values=nutrition[fdc_id]
    price=PRICE_REFERENCES['prices'][code]
    assert all(k in values for k in ['1008','1003','1004','1005']), (code,values)
    products[code]={'code':CANONICAL.get(code,'ref_'+code),'name':name,
        **{key:float(values[n].quantize(D('.0001'))) for key,n in [('kcal','1008'),('protein','1003'),('fat','1004'),('carbs','1005')]},
        'source':f"USDA FoodData Central SR Legacy, FDC {fdc_id}: {food[fdc_id]['description']}; basis: 100 g edible input in the stated raw/prepared condition. https://fdc.nal.usda.gov/food-details/{fdc_id}/nutrients ; carbohydrate is USDA total carbohydrate, including fibre. Нормализованная аллергенная группа по указанному составу; следы конкретного производителя требуют проверки упаковки.",
        'allergenReviewed':True,'allergens':allergens,
        'price100g':float(D(price['price100g'])),'priceEffectiveAt':PRICE_REFERENCES['effectiveAt'],
        'priceSource':price_source(price)}

cards=json.loads((DATA/'cards.json').read_text(encoding='utf-8'))
def card(number):return next(c for c in cards if c['card'].endswith(' N '+number))
def ingredient_code(name):
    s=name.lower()
    if 'для смазывания' in s and 'сливоч' in s:return 'butter'
    if 'сливоч' in s:return 'butter'
    if 'растител' in s:return 'sunflower'
    if s.startswith('соус: сметана') or 'сметана' in s:return 'sourcream'
    if 'молоко' in s:return 'milk'
    if 'мука пшенич' in s:return 'flour'
    if 'яйцо' in s:return 'egg'
    if 'говядина' in s:return 'beef'
    if 'филе без кожи' in s:return 'pollock'
    if 'соль' in s:return 'salt'
    if 'вода' in s:return 'water'
    if 'пшенн' in s:return 'millet'
    if 'гречнев' in s:return 'buckwheat'
    if 'рисовая' in s:return 'rice'
    if s=='сыр':return 'cheese'
    if 'яблок' in s:return 'apple_peeled'
    if 'горошек' in s:return 'peas'
    if 'цветная' in s:return 'cauliflower'
    if 'капуста' in s:return 'cabbage'
    if 'морковь' in s:return 'carrot'
    if 'свекла' in s:return 'beet'
    if 'картофель' in s:return 'potato'
    if 'лук репчатый' in s:return 'onion'
    if 'огурец' in s:return 'cucumber'
    raise ValueError('Unmapped ingredient: '+name)

def source_core(number,title,minutes,steps):
    c=card(number); amounts={};yield_g=None
    for row in c['ingredients'][2:]:
        name=row[0];s=name.lower()
        if s.startswith('выход готовой'):
            yield_g=D(row[1].replace(',','.'));continue
        if 'масса ' in s or 'минтай неразделанный' in s:continue
        if len(row)<2:raise ValueError(row)
        code=ingredient_code(name);amounts[code]=amounts.get(code,D(0))+D(row[1].replace(',','.'))
    assert yield_g and yield_g>0
    return {'title':title,'grams':yield_g,'ingredients':amounts,'minutes':minutes,'steps':steps,'sources':[number]}

cores={
 'millet':source_core('6.1','Пшённая каша на молоке',30,['Промойте пшено. Варите в указанной воде около 10 минут.','Добавьте горячее молоко и соль. Готовьте под крышкой до мягкости крупы, затем вмешайте масло.']),
 'milk_buckwheat':source_core('6.4','Гречневая каша на молоке',25,['Промойте гречку. Доведите смесь воды и молока до кипения.','Добавьте крупу и соль. Варите на небольшом огне до мягкости; в конце добавьте масло.']),
 'buckwheat':source_core('6.5а','Рассыпчатая гречка',25,['Промойте гречку. Залейте отмеренной водой, добавьте соль.','Варите на слабом огне под крышкой до мягкости и впитывания воды. Вмешайте масло. Молоко в этот вариант не добавляется.']),
 'rice':source_core('6.6','Рассыпчатый рис',25,['Промойте рис и всыпьте в кипящую подсоленную воду.','Готовьте до мягкости. При необходимости дайте стечь лишней воде; заправьте растительным маслом.']),
 'omelet':source_core('4.2','Запечённый омлет',20,['Смешайте яйца с молоком и солью до однородности.','Смажьте форму отмеренным маслом, влейте смесь слоем до 3 см. Запекайте при 180–200 °C до полной готовности, ориентировочно 10–15 минут.']),
 'cheese_omelet':source_core('4.3','Омлет с сыром',20,['Смешайте яйца, молоко, соль и растопленное масло.','Перелейте в форму, посыпьте тёртым сыром и запекайте при 180–200 °C до полной готовности.']),
 'meat':source_core('2.21','Паровые мясные колбаски с рисом',40,['Отварите рис в указанной воде. Пропустите говядину и лук через мясорубку.','Соедините фарш, рис, яйцо и соль. Тщательно перемешайте и сформуйте небольшие колбаски.','Готовьте на пару до полной готовности в центре изделия; не оставляйте сырую начинку.']),
 'fish':source_core('3.3','Паровое суфле из минтая',40,['Используйте именно филе без кожи и костей: не добавляйте одновременно массу целой рыбы из исходной техкарты. Отварите филе до готовности и измельчите.','Соедините с молоком, мукой, яйцом, солью и основной частью масла. Остатком масла смажьте форму.','Готовьте на пару до равномерного прогрева и полной готовности яичной смеси.']),
 'vegetables':source_core('7.4','Овощи в молочном соусе',35,['Нарежьте картофель, морковь и капусту. Подготовьте их до мягкости; слейте лишнюю воду. Горошек используйте без заливки.','Смешайте молоко с мукой, прогрейте до загустения. Добавьте масло и соль.','Соедините овощи, горошек и соус. Прогрейте под крышкой до готовности.']),
 'mash':source_core('7.1','Картофельное пюре',30,['Нарежьте подготовленный картофель и отварите до мягкости. Воду слейте.','Разомните горячий картофель, добавьте горячее молоко, соль и масло. Перемешайте до однородности.']),
 'cauliflower':source_core('7.21','Пюре из цветной капусты',25,['Разберите капусту на соцветия и отварите до мягкости.','Измельчите, соедините с маслом, солью и указанной питьевой водой. Прогрейте пюре.']),
 'carrot_apple':source_core('7.22','Морковно-яблочное пюре',25,['Нарежьте морковь и очищенное яблоко. Припустите с частью отмеренной воды до мягкости.','Измельчите до однородности, добавьте оставшуюся воду и прогрейте.']),
 'cucumber_salad':source_core('8.5а','Огуречный салат',5,['Вымойте огурец и нарежьте кружочками.','Соедините с отмеренным маслом и солью непосредственно перед подачей.']),
 'beet_salad':source_core('8.7','Свекольный салат',50,['Отварите свёклу до мягкости, остудите и подготовьте съедобную часть.','Нарежьте соломкой и заправьте отмеренным маслом.']),
 'beet_apple':source_core('8.8а','Салат из свёклы и яблока',50,['Отварите свёклу до мягкости и остудите. Очистите яблоко от кожицы и сердцевины.','Нарежьте свёклу и яблоко соломкой, соедините и заправьте растительным маслом.']),
 'cabbage_salad':source_core('8.10а','Салат из капусты и моркови',10,['Нашинкуйте вымытую капусту, натрите подготовленную морковь.','Слегка разомните капусту и соедините с морковью и отмеренным маслом.']),
}
def scaled(core,grams):
    factor=D(str(grams))/core['grams']
    return {'title':core['title'],'grams':D(str(grams)),'ingredients':{k:(v*factor).quantize(D('.001'),ROUND_HALF_UP) for k,v in core['ingredients'].items()},'minutes':core['minutes'],'steps':list(core['steps']),'sources':list(core['sources'])}
def raw(title,ingredients):return {'title':title,'grams':sum(D(str(v)) for v in ingredients.values()),'ingredients':{k:D(str(v)) for k,v in ingredients.items()},'minutes':5,'steps':['Подготовьте указанную съедобную часть продуктов: без косточек, несъедобной кожуры и сердцевин.','Нарежьте ингредиенты и соедините непосредственно перед подачей.'],'sources':[]}
def combine(parts,title):
    amounts={}
    for p in parts:
        for k,v in p['ingredients'].items():amounts[k]=amounts.get(k,D(0))+v
    return {'title':title,'grams':sum(p['grams'] for p in parts),'ingredients':amounts,'minutes':max(p['minutes'] for p in parts)+5,'steps':[s for p in parts for s in p['steps']]+['Соедините или подайте компоненты рядом; новый обжиг после соединения не требуется.'],'sources':sorted(set(s for p in parts for s in p['sources']))}
photos=json.loads((ROOT/'src/tools/content/reference-photos.json').read_text(encoding='utf-8'))['assets']
def photo_key(code):
    if code.startswith('breakfast_egg_') or code.startswith(('meal_omelet_','meal_cheese_omelet_')):return 'omelet'
    for key in ['millet','milk_buckwheat','buckwheat','rice']:
        if code.startswith('breakfast_'+key+'_'):return 'buckwheat' if key=='milk_buckwheat' else key
    for key in ['cottage','yogurt','fruit']:
        if code.startswith('snack_'+key+'_'):return key
    for code_suffix,key in [('cucumber_salad','cucumber'),('beet_salad','beet'),('beet_apple','beet'),('cabbage_salad','cabbage'),('tomato_cucumber','tomato_cucumber')]:
        if code=='snack_'+code_suffix:return key
    for key in ['meat','fish','vegetables']:
        if code.startswith('meal_'+key+'_'):return key
    raise ValueError('Missing photo mapping: '+code)
recipes=[]
def add(code,core,meals,tags,difficulty=2):
    photo=photos[photo_key(code)]
    credit='Фото похожего блюда: '+photo['title']+'. Автор: '+photo['author']+'. Источник: '+photo['sourcePage']+'. Неизменённое превью Wikimedia; при показе возможно CSS-кадрирование.'
    license_text=photo['license']+(' — '+photo['licenseUrl'] if photo['licenseUrl'] else '')
    mass=core['grams'];assert D(1)<=mass<=D(2000)
    totals={key:sum(D(str(products[k][key]))*g/D(100) for k,g in core['ingredients'].items()) for key in ['kcal','protein','fat','carbs']}
    source_links=[TECH+'#'+card(n)['anchor'] for n in core['sources']]
    basis='Справочная расчётная оценка по составу: сумма USDA SR Legacy на съедобные исходные массы, делённая на заданный готовый выход. Это не лабораторный анализ; точные потери при варке, сливе и смазывании формы не смоделированы. '
    if source_links:basis+='Адаптация техкарт '+', '.join(core['sources'])+'. Нормативные исходные массы и выход: '+PRIMARY+' ; таблицы: '+' ; '.join(source_links)+'. Молоко и масло адаптированы к явно указанным справочным продуктам USDA, поэтому исходные КБЖУ техкарт не копировались. '
    else:basis+='Авторская сборка без тепловой обработки: готовая масса равна сумме съедобных исходных масс. '
    basis+='Проверяйте фактический состав и возможные следы аллергенов на упаковке конкретных продуктов.'
    # Import limit is 3000 chars; keep the complete source mapping in src/tools/content/provenance.json.
    basis=basis[:2100]+'\n'+credit+' Лицензия: '+license_text+'. Фотография не подтверждает точный состав или размер порции.'
    assert len(basis)<=3000
    recipes.append({'code':'ref_'+code,'name':core['title'],'description':'Справочный рецепт с понятным составом. КБЖУ рассчитаны по опубликованной пищевой ценности ингредиентов; стоимость ориентировочная. Массы относятся к съедобной части.','difficulty':difficulty,'cookMinutes':core['minutes'],'yieldGrams':float(mass),'portionGrams':float(mass),
        **{key:float((v*D(100)/mass).quantize(D('.0001'),ROUND_HALF_UP)) for key,v in totals.items()},'nutritionBasis':basis,'imagePath':photo['path'],'imageAlt':'Фото похожего блюда, не точной порции: '+core['title'],'imageSource':credit,'imageLicense':license_text,'mealTypes':meals,'ingredients':[{'ingredient':products[k]['code'],'grams':float(g)} for k,g in sorted(core['ingredients'].items())],'steps':core['steps']+(['Масса готового выхода для этого расчёта — '+str(mass)+' г. Фактический выход зависит от испарения; при отличии итоговой массы КБЖУ на 100 г потребуют уточнения.'] if core['sources'] else []),'tags':tags})

fruit_names={'apple':'яблоком','banana':'бананом','pear':'грушей','orange':'апельсином','grapes':'виноградом'}
for grain in ['millet','milk_buckwheat','buckwheat','rice']:
    for topping in [None,'apple','banana','pear','mixed']:
        base=scaled(cores[grain],200)
        if topping:
            amounts={'apple':30,'banana':30} if topping=='mixed' else {topping:60}
            label='яблоком и бананом' if topping=='mixed' else fruit_names[topping]
            base=combine([base,raw('Фрукты',amounts)],base['title']+' с '+label)
        add('breakfast_'+grain+'_'+str(topping or 'plain'),base,['BREAKFAST'],['home','grain'])
for i,(main,topping) in enumerate([('omelet',None),('omelet','tomato'),('omelet','cucumber'),('cheese_omelet',None),('cheese_omelet','tomato')]):
    base=scaled(cores[main],180)
    if topping:base=combine([base,raw('Свежие овощи',{topping:80})],base['title']+' с '+('помидорами' if topping=='tomato' else 'огурцом'))
    add('breakfast_egg_'+str(i+1),base,['BREAKFAST'],['home','protein'])
for dairy in ['cottage','yogurt']:
    for fruit,label in fruit_names.items():
        title=('Зернёный творог' if dairy=='cottage' else 'Натуральный йогурт')+' с '+label
        add('snack_'+dairy+'_'+fruit,raw(title,{dairy:150,fruit:80}),['SNACK'],['quick','dairy'],0)
for a,b in itertools.combinations(fruit_names,2):
    title='Фруктовая тарелка с '+fruit_names[a]+' и '+fruit_names[b]
    add('snack_fruit_'+a+'_'+b,raw(title,{a:100,b:100}),['SNACK'],['quick','fruit'],0)
for key in ['cucumber_salad','beet_salad','beet_apple','cabbage_salad']:
    add('snack_'+key,scaled(cores[key],150),['SNACK'],['home','vegetable'],1 if 'beet' in key else 0)
add('snack_tomato_cucumber',raw('Салат из огурцов и помидоров',{'tomato':100,'cucumber':100,'sunflower':5}),['SNACK'],['quick','vegetable'],0)

sides=[scaled(cores[k],170) for k in ['buckwheat','rice','mash','cauliflower','carrot_apple']]
for grain,vegetable,label in [('rice','tomato','Рис с помидорами'),('rice','cucumber','Рис со свежим огурцом'),('buckwheat','tomato','Гречка с помидорами'),('mash','cucumber','Картофельное пюре со свежим огурцом'),('cauliflower','carrot','Цветная капуста с хрустящей морковью')]:
    sides.append(combine([scaled(cores[grain],120),raw('Свежие овощи',{vegetable:50})],label))
for main in ['meat','fish','omelet','cheese_omelet','vegetables']:
    for n,side in enumerate(sides):
        base=combine([scaled(cores[main],140),side],cores[main]['title']+' · '+side['title'].lower())
        add('meal_'+main+'_'+str(n+1),base,['LUNCH','DINNER'],['home','vegetable' if main=='vegetables' else 'protein'],3 if main in ['meat','fish'] else 2)

assert len(recipes)==100,len(recipes)
assert len({r['code'] for r in recipes})==100
assert len({r['name'] for r in recipes})==100
dual_meal_index = 0
for recipe in recipes:
    meal_types = recipe['mealTypes']
    if len(meal_types) == 1:
        recipe['primaryFeedType'] = meal_types[0]
    else:
        assert set(meal_types) == {'LUNCH', 'DINNER'}, recipe['code']
        recipe['primaryFeedType'] = ('LUNCH', 'DINNER')[dual_meal_index % 2]
        dual_meal_index += 1
used={a['ingredient'] for r in recipes for a in r['ingredients']}
doc={'schemaVersion':1,'demonstration':True,'replaceActive':True,'ingredients':[p for p in products.values() if p['code'] in used],'dishes':recipes,
     'tags':[{'code':c,'name':n,'category':'GROUP'} for c,n in [('home','Домашняя кухня'),('quick','Быстро и просто'),('grain','Крупы'),('protein','Блюда с белковыми продуктами'),('dairy','Молочные блюда'),('fruit','Фрукты'),('vegetable','Овощи')]]}
out=ROOT/'src/main/resources/catalog/reference-100.json';out.write_text(json.dumps(doc,ensure_ascii=False,indent=2),encoding='utf-8')
assets=ROOT/'src/main/resources/static/images/catalog';assets.mkdir(parents=True,exist_ok=True)
for r in recipes:
    h=int(hashlib.sha256(r['code'].encode()).hexdigest()[:8],16)
    bg=['#e7d7b9','#d4dfc6','#efcdbc','#cdd8df','#dfd3cb'][h%5]
    main='#c4a573' if r['code'].startswith('ref_breakfast') else '#9f6e46' if 'meat' in r['code'] else '#eed68e' if 'omelet' in r['code'] else '#8fb567'
    dots=''.join(f'<circle cx="{285+(i*37+h)%230}" cy="{180+(i*29+h//7)%175}" r="{8+i%5}" fill="{["#ca7755","#688a46","#efdaa0"][i%3]}"/>' for i in range(14))
    svg=f'<svg xmlns="http://www.w3.org/2000/svg" width="800" height="560" viewBox="0 0 800 560"><rect width="800" height="560" fill="{bg}"/><ellipse cx="400" cy="320" rx="220" ry="150" fill="#354535" opacity=".08"/><circle cx="400" cy="275" r="195" fill="#faf8ef"/><circle cx="400" cy="275" r="155" fill="{main}"/>{dots}<path d="M640 140v270M160 140v270m-13-270v70q13 20 26 0v-70" stroke="#faf8ef" stroke-width="9" stroke-linecap="round" fill="none"/></svg>'
    (assets/(r['code']+'.svg')).write_text(svg,encoding='utf-8')
provenance={'status':'REFERENCE_REQUIRES_OPERATOR_REVIEW','recipeCount':100,'notLaboratoryMeasurements':True,'supplierTraceAllergensVerified':False,'pricesAreEditorialEstimates':False,'priceConversionsContainAssumptions':True,'priceReferenceFile':'src/tools/content/reference-prices.json','images':'14 licensed photographs of similar dishes, explicitly labelled; original SVG assets retained for historical recipe versions','photoReferenceFile':'src/tools/content/reference-photos.json','nutrientDataset':SOURCE,'nutrientArchiveSha256':hashlib.sha256((DATA/'usda-sr.zip').read_bytes()).hexdigest(),'recipePrimaryPdf':PRIMARY,'recipePrimaryPdfSha256':hashlib.sha256((DATA/'recipes-official.pdf').read_bytes()).hexdigest(),'recipeTableMirror':TECH,'components':{k:{'techCards':v['sources'],'readyYieldGrams':float(v['grams'])} for k,v in cores.items()},'fdcRecords':{code:{'id':fdc_id,'description':food[fdc_id]['description']} for code,fdc_id,*_ in DEFINITIONS},'publicationNote':'demonstration=true intentionally retained: supplier labels and final recipe review remain pending; prices use documented historical/category references with explicit conversion assumptions. Do not present the catalog as medically verified.'}
(ROOT/'content').mkdir(exist_ok=True)
(ROOT/'src/tools/content/provenance.json').write_text(json.dumps(provenance,ensure_ascii=False,indent=2),encoding='utf-8')
print('Built',len(recipes),'recipes with',len(doc['ingredients']),'ingredients; sources and limitations recorded.')
