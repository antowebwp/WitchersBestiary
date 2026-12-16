"""Generate the school skills, smithing recipes and template assets."""
import json
from pathlib import Path
from PIL import Image, ImageDraw

root = Path(__file__).resolve().parents[1]
resources = root / 'src/main/resources'
assets = resources / 'assets/witchersbestiary'
data = resources / 'data/witchersbestiary'
tree = data / 'puffish_skills/categories/witcher_schools'

def read(path):
    return json.loads(path.read_text(encoding='utf-8'))

def write(path, value):
    path.write_text(json.dumps(value, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')

# Keep definitions and links for the original eighteen keys.
schools = {
    'wolf': ('Волка', 'drowner_claw', 'fiend_horn', '#747f88',
             ('Sword damage|Урон мечом|+1.5% sword damage against monsters|+1,5% урона мечом по чудовищам',
              'Oils|Масла|+1 percentage point matching oil damage|+1 п. п. бонуса подходящего масла',
              'Cadence|Ритм|+4 ticks to sword follow-through window|+4 такта к окну связки',
              'Harmony|Гармония|+5 percentage points to follow-through damage|+5 п. п. урона связки',
              'Witcher harmony|Ведьмачья гармония|+8 further points of follow-through damage|Ещё +8 п. п. урона связки')),
    'cat': ('Кота', 'venom_gland', 'fiend_eye', '#936264',
            ('Footwork|Поступь|+1% movement speed|+1% скорости движения',
             'Sword speed|Скорость меча|+1.5% attack speed|+1,5% скорости атаки',
             'Pounce|Прыжок|+2% sword damage when descending on a monster|+2% урона мечом по чудовищам при падении',
             'Rhythm|Ритм|Three confirmed hits up to 5s apart grant Speed for 3s|Три попадания с интервалами до 5 с дают скорость на 3 с',
             'Predatory grace|Хищная грация|+5 percentage points movement speed during the streak bonus|+5 п. п. скорости в серии')),
    'bear': ('Медведя', 'gravebound_steel_fragment', 'fiend_horn', '#9c8062',
             ('Protection|Защита|−1% incoming monster damage|−1% входящего урона от чудовищ',
              'Stability|Устойчивость|+0.025 knockback resistance|+0,025 сопротивления отбрасыванию',
              'Vitality|Живучесть|+1 maximum HP|+1 ед. максимального здоровья',
              'Reinforcement|Укрепление|+8% Quen capacity|+8% ёмкости Квена',
              'Unbreakable|Несокрушимость|Heavy hits and Quen breaks grant brief protection against monsters|Сильные удары и поломка Квена дают краткую защиту от чудовищ')),
    'griffin': ('Грифона', 'drowner_essence', 'fiend_eye', '#b08b50',
                ('Power|Мощность|+2 percentage points sign damage|+2 п. п. урона знаков',
                 'Focus|Концентрация|+2 percentage points concentration recovery|+2 п. п. восстановления концентрации',
                 'Efficiency|Эффективность|−1 percentage point of sign cast cost, rounded down|−1 п. п. стоимости знака с округлением вниз',
                 'Attunement|Настройка|+5 percentage points sign damage|+5 п. п. урона знаков',
                 'Supremacy|Превосходство|+8% effectiveness every fourth eligible sign|+8% эффективности каждого четвёртого подходящего знака')),
    'viper': ('Змеи', 'venom_gland', 'gravebound_steel_fragment', '#7c8760',
              ('Precision|Точность|+1.5% sword damage against poisoned monsters|+1,5% урона мечом по отравленным чудовищам',
               'Venom duration|Стойкость яда|+5 ticks to learned Poison|+5 тактов к изученному яду',
               'Weakness|Слабость|+5 ticks to learned Weakness|+5 тактов к изученной слабости',
               'Antihealing|Подавление лечения|Learned sword poison suppresses Higher Vampire regeneration for 2s|Изученный яд меча подавляет регенерацию Высшего вампира на 2 с',
               'Toxic blood|Ядовитая кровь|Third confirmed hit applies Poison II to susceptible monsters every 8s|Третье попадание накладывает яд II на уязвимое чудовище раз в 8 с')),
    'manticore': ('Мантикоры', 'drowner_essence', 'fiend_eye', '#a58a56',
                  ('Distillation|Перегонка|+3 percentage points hunter elixir duration|+3 п. п. длительности охотничьего эликсира',
                   'Oil preparation|Подготовка масла|+1 percentage point matching oil bonus|+1 п. п. бонуса подходящего масла',
                   'Bomb charges|Заряды бомб|+2 percentage points direct bomb damage|+2 п. п. прямого урона бомб',
                   'Blast radius|Радиус взрыва|+0.25 block radius for direct bombs|+0,25 блока радиуса прямых бомб',
                   'Adaptation|Адаптация|Another +0.25 block radius for direct bombs|Ещё +0,25 блока радиуса прямых бомб')),
}
nodes = read(tree / 'skills.json')
defs = read(tree / 'definitions.json')
links = read(tree / 'connections.json')
edges = links['normal'].setdefault('unidirectional', [])
links['normal']['bidirectional'] = [pair for pair in links['normal']['bidirectional']
    if all('_track' not in key and not key.endswith(('_expert','_master')) for key in pair)]
langs = [assets / 'lang' / f'{lang}.json' for lang in ('en_us', 'ru_ru')]
translations = [read(lang) for lang in langs]

def node(key, x, y, label, icon):
    nodes[key] = dict(definition=key, x=x, y=y, root=False)
    translation = 'school.tree.' + key
    defs[key] = dict(title=dict(translate=translation), description=dict(translate=translation+'.tip'),
                     cost=1, icon=dict(type='item', data=dict(item=icon)))
    for i, lang in enumerate(translations):
        lang[translation], lang[translation+'.tip'] = label[i], label[i+2]

def edge(a, b):
    if [a, b] not in edges:
        edges.append([a, b])

def item(id):
    return dict(item=id if ':' in id else 'witchersbestiary:'+id)

master_text = {
 'wolf': ('+10 percentage points on the sword hit after a sign.', '+10 п. п. к удару мечом после знака.'),
 'cat': ('Three timely sword hits grant movement and improve descending strikes.', 'Три быстрых попадания ускоряют движение и усиливают удары в падении.'),
 'bear': ('Heavy monster hits and Quen breaks grant brief protection.', 'Сильные удары чудовищ и поломка Квена дают краткую защиту.'),
 'griffin': ('Adds 10 percentage points to every fourth eligible sign boost.', '+10 п. п. к усилению каждого четвёртого подходящего знака.'),
 'viper': ('Three hits on one monster inflict stronger poison with a cooldown.', 'Три попадания по одному чудовищу накладывают усиленный яд с перезарядкой.'),
 'manticore': ('Improves matching oils, hunter elixir duration and direct bomb damage.', 'Усиливает подходящие масла, длительность охотничьих эликсиров и прямой урон бомб.'),
}
matrix = ['# Матрица навыков' , '', '| ID | Навык | Эффект | Цена |', '|---|---|---|---:|']
templates = ['# Школьные шаблоны', '', '| Registry ID | Материал чертежа и улучшения |', '|---|---|']

for index, (school, (russian, enhanced, master, color, tracks)) in enumerate(schools.items()):
    origin = (index % 3) * 260
    top = (index // 3) * 455
    for rank in range(1,4):
        key = f'{school}_{rank}'
        nodes[key].update(x=origin+(rank-1)*65, y=top+(rank-1)*52)
    for i, lang in enumerate(translations):
        lang['school.armor.master.'+school]=master_text[school][i]
        lang['school.armor.master']=('Mastercrafted set: %s','Мастерский комплект: %s')[i]
    translations[0]['school.tree.'+school+'_1'] = school.title()+' School'
    translations[1]['school.tree.'+school+'_1'] = 'Школа '+russian
    for column in range(3):
        parent = f'{school}_{column+1}'
        for rank in range(1,6):
            key = f'{school}_track{column+1}_{rank}'
            label = tracks[column].split('|')
            label[:2] = [f'{name} {rank}' for name in label[:2]]
            node(key, origin+column*65, top+144+rank*34, label, 'witchersbestiary:'+school+'_helmet')
            edge(parent, key)
            parent = key
    node(school+'_expert', origin+65, top+354, tracks[3].split('|'), 'witchersbestiary:'+school+'_steel_sword')
    # Link the last rank of each track. Skills 0.17.3 accepts any connected unlocked prerequisite.
    for column in range(1,4):
        edge(f'{school}_track{column}_5', school+'_expert')
    node(school+'_master', origin+65, top+399, tracks[4].split('|'), 'witchersbestiary:'+school+'_silver_sword')
    edge(school+'_expert', school+'_master')
    for tier, material, previous in [('enhanced', enhanced, ''), ('mastercrafted', master, 'enhanced_')]:
        name = f'{school}_{tier}_template'
        templates.append(f'| `witchersbestiary:{name}` | `witchersbestiary:{material}` |')
        if school in ('wolf','viper','manticore'):
            img=Image.new('RGBA',(16,16))
            draw=ImageDraw.Draw(img)
            draw.polygon([(2,3),(5,1),(12,1),(14,4),(14,12),(11,15),(3,15),(1,12),(1,5)],
                         fill='#302824',outline='#171413')
            draw.polygon([(3,4),(6,2),(11,2),(13,5),(13,12),(10,14),(3,14),(2,11),(2,6)],
                         fill='#c0aa7f' if tier=='enhanced' else '#d3ba83')
            draw.line([(3,11),(3,6),(6,3),(11,3)],fill='#e8d5a5')
            draw.line([(4,13),(10,13),(12,11)],fill='#78654b')
            marks={'wolf':[(4,6),(7,9),(11,6),(9,10),(7,12),(6,9)],
                   'viper':[(10,5),(5,5),(4,7),(9,8),(10,10),(8,12),(5,12)],
                   'manticore':[(6,5),(10,5),(8,8),(10,11),(9,12),(5,12),(4,11),(6,8),(6,5)]}
            draw.line(marks[school],fill=color,width=2)
            if tier=='mastercrafted':
                for x,y in [(4,4),(11,4),(4,12),(11,12)]:
                    draw.point((x,y),fill='#963c33')
            img.save(assets/'textures/item'/f'{name}.png')
            tex='witchersbestiary:item/'+name
            elements=[]
            for y in range(16):
                for x in range(16):
                    if not img.getpixel((x,y))[3]:
                        continue
                    faces={face:dict(texture='#paper',uv=[x,y,x+1,y+1])
                           for face in ('north','south','east','west','up','down')}
                    elements.append({'from':[x,15-y,7.6],'to':[x+1,16-y,8.4],'faces':faces})
            write(assets/'models/item'/f'{name}.json',dict(gui_light='front',textures=dict(paper=tex,particle=tex),
                  elements=elements,display=dict(thirdperson_righthand=dict(scale=[.55]*3),
                                                 firstperson_righthand=dict(scale=[.65]*3))))
        translations[0]['item.witchersbestiary.'+name] = f'{school.title()} {tier} smithing template'
        translations[1]['item.witchersbestiary.'+name] = f'Шаблон школы {russian} ({("улучшенный" if not previous else "мастерский")})'
        base = 'minecraft:netherite_scrap' if previous else 'minecraft:iron_block'
        write(data/'recipe'/f'{name}.json', dict(type='minecraft:crafting_shaped',pattern=[' M ','PBP',' D '],
              key=dict(M=item(material),P=item('minecraft:paper'),B=item(base),D=item('minecraft:diamond')),
              result=dict(id='witchersbestiary:'+name,count=4)))
        write(data/'recipe'/f'copy_{name}.json', dict(type='minecraft:crafting_shaped',pattern=['DMD','DTD','DMD'],
              key=dict(D=item('minecraft:diamond'),M=item(material),T=item(name)),
              result=dict(id='witchersbestiary:'+name,count=2)))
        for part in ('helmet','chestplate','leggings','boots'):
            result = f'{school}_{tier}_{part}'
            assert (data/'recipe'/f'{school}_{part}.json').is_file()
            write(data/'recipe'/f'{result}.json',dict(type='minecraft:smithing_transform',template=item(name),
                  base=item(f'{school}_{previous}{part}'),addition=item(material),result=dict(id='witchersbestiary:'+result)))
    for locale, lang in zip(('en_us','ru_ru'),translations):
        entry=assets/f'patchouli_books/bestiary/{locale}/entries'/f'school_{school}_gear.json'
        content=read(entry)
        for tier in ('enhanced','mastercrafted'):
            recipe=f'witchersbestiary:{school}_{tier}_template'
            if not any(page.get('recipe')==recipe for page in content['pages']):
                content['pages'].append(dict(type='patchouli:crafting',recipe=recipe))
        write(entry,content)

for key in sorted(nodes):
    definition=defs[nodes[key]['definition']]
    label,tip=(translations[1][definition[k]['translate']] for k in ('title','description'))
    matrix.append(f'| `{key}` | {label} | {tip} | {definition["cost"]} |')
assert len(nodes)==len(defs)==120 and len({(n['x'],n['y']) for n in nodes.values()})==120
for file, value in [('skills',nodes),('definitions',defs),('connections',links)]:
    write(tree/(file+'.json'),value)
for path, lang in zip(langs,translations):
    write(path,lang)
for name,lines in [('RPG02_SKILLS.md',matrix),('RPG02_TEMPLATES.md',templates)]:
    (root/'docs/schools'/name).write_text('\n'.join(lines)+'\n',encoding='utf-8')
