"""Standalone contact sheet from unmodified client captures."""
from pathlib import Path
from base64 import b64encode
import sys

root = Path("build/armor-r3")
schools = dict(viper="Змея", wolf="Волк", manticore="Мантикора", cat="Кот", bear="Медведь", griffin="Грифон")
html = """<!doctype html><html lang=ru><meta charset=utf-8><title>Школы · R3</title>
<style>
body{background:#121517;color:#ece3cd;font:16px system-ui;margin:4vw auto;max-width:1450px;padding:0 3vw}
h1,h2{font:normal clamp(26px,3vw,54px) Georgia;margin:1.2em 0 .45em}
h3,small,a{color:#d8b27e;letter-spacing:.08em}a{margin-right:1em}
section{display:grid;grid-template-columns:repeat(3,1fr);gap:8px}
figure{margin:0;min-width:0}img{display:block;width:100%;height:auto;aspect-ratio:1/1;object-fit:cover;cursor:zoom-in}
figcaption{padding:9px 0 16px}.test{grid-template-columns:repeat(6,1fr);filter:grayscale(1) contrast(1.35)}
.test img{aspect-ratio:.68}.motion img{aspect-ratio:1.3}
dialog{background:#111;border:none;padding:0}dialog img{width:min(94vw,130vh);aspect-ratio:auto;cursor:zoom-out}
dialog::backdrop{background:#000c}button{background:#262a2c;color:inherit;padding:.6em;border:1px solid #665a44}
@media(max-width:750px){.test{grid-template-columns:repeat(3,1fr)}figcaption{font-size:12px}}
</style>
<small>WITCHER’S BESTIARY　 /　 0.23.0　 /　 R3</small>
<h1>Доспехи шести школ</h1>
<a href=#tiers>18 комплектов</a><a href=#helms>Шлемы</a><a href=#motion>Движение</a>
<h2>Силуэты</h2>Мастерские комплекты без подписей. Нажмите на кадр, чтобы открыть оригинал.
<section class=test>"""
images = {}


def frame(name, caption=""):
    global html
    images[name] = b64encode((root / (name + ".png")).read_bytes()).decode()
    html += f'<figure><img data-id="{name}"><figcaption>{caption}</figcaption></figure>'


for key in ("cat", "wolf", "viper", "manticore", "griffin", "bear"):
    frame(key + "-2")
html += """</section><h2 id=tiers>Три уровня защиты</h2>
<button onclick="document.querySelector('main').style.filter=this.checked?'':'grayscale(1)';this.checked=!this.checked">Цвет / серый</button><main>"""
for key, title in schools.items():
    html += f"<h3>{title}</h3><section>"
    for i, tier in enumerate(("I · Базовый", "II · Улучшенный", "III · Мастерский")):
        frame(f"{key}-{i}", tier)
    html += "</section>"
html += "</main><h2 id=helms>Мастерские шлемы</h2><section>"
for key, title in schools.items():
    frame(key + "-helm", title)
html += '</section><h2 id=motion>Проверочные позы</h2>Клиентская постановка движений в Minecraft. Прыжок имитирован смещением модели.<section class=motion>'
for key, title in zip("walk run crouch jump swing mixed first attack pair".split(),
                      ("Шаг", "Бег", "Приседание", "В воздухе", "Взмах мечом", "Смешанная экипировка", "Вид от первого лица · руки скрыты", "Атака · два персонажа", "Смешанный набор · анфас")):
    frame(key, title)
html += '</section><dialog onclick="this.close()"><img></dialog><script>const data=' + str(images) + """
const dialog=document.querySelector('dialog')
document.querySelectorAll('[data-id]').forEach(i=>{
 i.src='data:image/png;base64,'+data[i.dataset.id]
 i.onclick=()=>{dialog.firstChild.src=i.src;dialog.showModal()}
})
</script></html>"""
with Path(sys.argv[1]).open("x", encoding="utf8") as out:
    out.write(html)
