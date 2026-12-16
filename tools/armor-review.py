from pathlib import Path
import base64,shutil
root=Path('build/armor-r2')
import argparse
parser=argparse.ArgumentParser()
parser.add_argument('destination',type=Path)
dest=parser.parse_args().destination
dest.mkdir(parents=True,exist_ok=True)
art=Path('src/main/resources/assets/witchersbestiary/textures/item')
db=[
('wolf',9,'Волк','Кованый излом','Две сходящиеся стальные пластины, длинная переносица и скошенные нащёчники. Три ряда наплечников уравновешивают кирасу. На спине видны скрещённые ремни.','676f74 553229 38393a b59670'),
('viper',12,'Змея','Низкий капюшон','Край капюшона нависает над узкой прорезью. Бронзовые зажимы удерживают тёмную полумаску. Плечи узкие, нагрудные пластины заходят одна на другую. На бедре закреплены ножны.','353a27 27231f 414339 988363'),
('manticore',15,'Мантикора','Шлем странника','Короткий гребень уходит назад над косой обмоткой. Затыльник и боковые клапаны защищают шею. Плечи прикрывает выцветшая накидка, за спиной закреплены ранец и скатка. На груди три флакона.','97805a 493025 665348 bc9352'),
('cat',6,'Кот','Парные рёбра','Две узкие пластины поднимаются по краям кожаного шлема. Тонкая угловатая полумаска оставляет нижнюю часть лица открытой. Корпус сохранён.','231e23 5c2e36 a09a91'),
('bear',3,'Медведь','Глухое забрало','Широкая лобовая пластина, тяжёлые височные щитки и подбородник с вертикальными щелями. Воротник расширяет силуэт у шеи. Корпус сохранён.','2c2523 4a3435 ba9c7e'),
('griffin',0,'Грифон','Крылатый профиль','Три ступени височных пластин направлены назад. Центральный клин выступает над переносицей. Корпус сохранён.','302b29 344252 d1a153')]
def img(p,folder,label,kind=''):
 assert p.is_file(),p
 d=dest/folder;d.mkdir(exist_ok=True)
 shutil.copy2(p,d/p.name)
 return f'<figure class="{kind}"><a href="{folder}/{p.name}"><img alt="{label}" src="data:image/png;base64,{base64.b64encode(p.read_bytes()).decode()}"></a><figcaption>{label}</figcaption></figure>'
page="""<!doctype html><html lang=ru><meta charset=utf-8><meta name=viewport content="width=device-width, initial-scale=1"><title>Школы • Ревизия II</title>
<style>
*{box-sizing:border-box}body{margin:auto;background:#171918;color:#eee8da;max-width:1400px;padding:4vw;font:17px/1.55 Segoe UI, sans-serif}
header,section{border-bottom:1px solid #5a5548;padding:28px 0}h1,h2{font:normal clamp(34px,4vw,63px) Georgia;margin:.15em 0}
nav,.grid,.compare,.icons{display:grid;grid-template-columns:repeat(4,1fr);gap:12px}
nav{grid-template-columns:repeat(6,1fr)}a{color:#e5c797;text-decoration:none}a:hover{color:white}figure{margin:0}img{display:block;width:100%;object-fit:cover;background:#262826}
.grid img{aspect-ratio:.72}.compare img{aspect-ratio:1.2}.compare{grid-template-columns:repeat(2,1fr);margin:20px 0}
.icons{max-width:550px;margin:20px 0}.icons img{image-rendering:pixelated;padding:12%}
figcaption,small{font-size:13px;letter-spacing:.06em;color:#c3b9a6;padding:5px 0}p{max-width:790px;color:#c9c6bd}
i{display:inline-block;width:64px;height:16px;margin:0 3px 16px 0}.heads{display:grid;grid-template-columns:repeat(3,1fr);gap:12px}
.heads img{aspect-ratio:1.1}section{break-inside:avoid}
.heads figure{min-width:0}.heads a{display:block;overflow:hidden}.heads img{transition:filter .15s}
#mono:checked~.heads img{filter:grayscale(1)}
#distance:checked~.heads img{max-width:152px;margin:auto}
input{accent-color:#c1a473;margin:24px 6px 0 0}label{cursor:pointer;margin-right:22px}
@media print{body{padding:0}section{break-before:page}a,figcaption,p,h2,small{color:black}input,label{display:none}}
@media(max-width:740px){.grid,.heads{grid-template-columns:1fr 1fr}nav{grid-template-columns:repeat(3,1fr)}figcaption{font-size:11px}}
</style><header id=top><small>WITCHER’S BESTIARY　 /　 WS-02　 /　 РЕВИЗИЯ II</small><h1>Шесть силуэтов</h1>
<p>Базовый уровень экипировки в Minecraft 1.21.1. Сначала сравните шлемы, затем выберите школу. Нажмите на кадр, чтобы открыть исходный PNG. Изображения прежней версии сняты с другой дистанции. Для новой ревизии используется модель игрока в изолированном тестовом мире. Иконки показаны в увеличении из игровых текстур.</p><nav>"""
page+=''.join(f'<a href="#{s}">{name}</a>' for s,i,name,*_ in db)+'</nav></header><input type=checkbox id=mono><label for=mono>Шлемы без цвета</label><input type=checkbox id=distance><label for=distance>Уменьшить для сравнения</label><section class=heads>'
page+=''.join(img(root/f'{s}-helm.png',s,name) for s,i,name,*_ in db)+'</section>'
for s,i,name,title,desc,sw in db:
 page+=f'<section id="{s}"><small>{title.upper()}</small><h2>{name}</h2><p>{desc}</p>'
 page+=''.join(f'<i style="background:#{v}"></i>' for v in sw.split())
 page+='<div class=grid>'+''.join(img(root/f'{s}-{v}.png',s,label) for v,label in zip(['front','side','back','angle'],['Спереди','Сбоку','Сзади','Под углом 45°']))+'</div>'
 if i>=9:
  page+='<div class=icons>'+''.join(img(art/f'{s}_{part}.png',s,label) for part,label in zip(['helmet','chestplate','leggings','boots'],['Шлем','Нагрудник','Поножи','Сапоги']))+'</div>'
 page+='<div class=compare>'+img(Path('build/ws-bc')/f'armor-{i}.png',s,'До ревизии')+img(root/f'{s}-angle.png',s,'После ревизии')+'</div><a href="#top">К шлемам ↑</a></section>'
(dest/'Review.html').write_text(page+'</html>',encoding='utf8')
print(dest)
