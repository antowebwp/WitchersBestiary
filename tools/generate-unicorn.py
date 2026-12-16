"""Build the original stepped unicorn geometry and its pixel atlas."""
import json
import math
import random
from pathlib import Path
from PIL import Image

ROOT = Path(__file__).resolve().parents[1] / "src/main/resources/assets/witchersbestiary"
SIZE = 512
# Uniform growth preserves the angles of the horn, face and stepped locks.
SCALE = 1
atlas = Image.new("RGBA", (SIZE, SIZE))
glow = Image.new("RGBA", (SIZE, SIZE))
rng = random.Random(22001)
bones = []
x = y = height = 0
palette = {
    "coat": (214, 211, 205), "chest": (188, 182, 174), "muzzle": (92, 87, 83),
    "hoof": (59, 56, 57), "pearl": (212, 206, 191), "silver": (156, 154, 153),
    "shadow": (126, 125, 129), "gold": (184, 158, 113), "ivory": (219, 199, 161),
    "eye": (160, 133, 85), "lash": (46, 43, 44), "glint": (237, 228, 199),
    "ear": (111, 95, 92), "leather": (89, 65, 53), "binding": (127, 94, 67),
}

def bone(name, pivot, parent=None):
    result = dict(name=name, pivot=[round(value * SCALE, 5) for value in pivot], cubes=[])
    if parent:
        result["parent"] = parent
    bones.append(result)
    return result

def cube(b, origin, size, color, rotation=None, pivot=None):
    global x, y, height
    origin = [round(value * SCALE, 5) for value in origin]
    size = [round(value * SCALE, 5) for value in size]
    w, h, d = [math.ceil(v) for v in size]
    width, depth = 2*(w+d), h+d
    if x + width > SIZE:
        x, y, height = 0, y+height+1, 0
    assert y+depth <= SIZE
    a = dict(origin=origin, size=size, uv={
        face:dict(uv=[x+u,y+v],uv_size=[du,dv])
        for face,u,v,du,dv in [('west',0,d,d,h),('east',d+w,d,d,h),
            ('north',d,d,w,h),('south',2*d+w,d,w,h),
            ('up',d+w,d,-w,-d),('down',d+2*w,0,-w,d)]})
    if rotation:
        a.update(rotation=rotation, pivot=[round(value * SCALE, 5) for value in pivot])
    b["cubes"].append(a)
    base = palette[color]
    for yy in range(depth):
        for xx in range(width):
            noise = rng.choice([-5, -2, 0, 0, 2, 4])
            if color in ("coat", "chest", "muzzle"):
                # Fine grain over broad, downward shading and soft dapples.
                noise += round(8 - yy * 21 / depth + 6 * math.sin(xx * .7 + yy * .45) + 4*math.cos(xx*.34-yy*.8))
            elif color in ("pearl", "silver", "shadow"):
                noise += (7, -5, 2, -2)[xx % 4] + round(4 - yy * 8 / depth)
            elif color in ("ivory", "gold"):
                noise += 9 if yy == d else -5 if yy == depth - 1 else 0
            shade = 1
            if color in ('coat','chest','pearl','silver','shadow','rose','muzzle'):
                shade = .61 if yy<d else .78 if d<=xx<d+w or xx>=2*d+w else 1
            if color in ('pearl','silver','shadow','rose'):
                noise += (11,-12,4,-5,9)[xx%5]
            atlas.putpixel((x+xx, y+yy), tuple(max(0, min(255, round((v+noise)*shade))) for v in base)+(255,))
    if b["name"] == "horn" and color == "ivory":
        glow.paste((230, 178, 253, 255), (x, y, x+width, y+depth))
    x += width+1
    height = max(height,depth)

def block(b,X,Y,Z,w,h,d,c='coat',a=0,r=0):
    cube(b,[X-w/2,Y-h/2,Z-d/2],[w,h,d],c,[a,0,r],[X,Y,Z])

palette.update(coat=(249,242,250),chest=(213,194,225),pearl=(255,236,250),
 silver=(210,179,241),shadow=(168,133,202),hoof=(56,55,72),muzzle=(184,155,181),
 eye=(181,94,255),rose=(252,181,212),lid=(128,87,137),iris=(241,167,255),lash=(24,26,45),glint=(250,255,255),gold=(230,161,201),ivory=(255,242,252))
body=bone('body',[0,21,0])
block(body,0,20.8,0,10.8,10.6,20)
block(body,0,20.7,-8.7,10.45,12.6,8.6,'coat',10)
block(body,0,19.5,-11,8.3,9.3,5,'coat',12)
block(body,0,16.3,-1.7,9.4,4.7,15,'chest',-5)
block(body,0,21.3,9.1,11.3,11.1,8.5,'coat',-7)
block(body,0,22.2,12,9.1,8.6,4.6,'coat',-14)
block(body,0,25.3,-6,8.6,3.8,8.2,'coat',9)
neck=bone('neck',[0,22,-9],'body')
block(neck,0,26,-11,7.8,11,8.1,'coat',32)
block(neck,0,31,-14.5,6.45,10,6.9,'coat',29)
block(neck,0,34.4,-16.3,5.75,6,6.3,'coat',17)
block(neck,0,27,-14.5,5.4,10.4,3.5,'chest',27)
head=bone('head',[0,34,-16],'neck')
block(head,0,33.7,-18.5,6.22,7.1,7.1,'coat',12)
block(head,0,31.1,-22,5.12,5.38,8.4,'coat',40)
block(head,0,29.3,-21.5,4.55,3.6,7.9,'chest',39)
block(head,0,27.7,-25.5,4.85,4,4.15,'muzzle',39)
block(head,0,26.36,-24.4,4.23,1.98,3.92,'chest',39)
block(head,0,26.41,-25.24,4.72,.24,3.85,'hoof',39)
eyes=bone('eyes',[0,34,-20.4],'head')
for s,name in [(-1,'left'),(1,'right')]:
    block(head,s*2.7,32.2,-18.5,1.15,4.6,4.65,'coat',20)
    block(head,s*2.42,28,-26.44,.28,.99,1.44,'lash',25)
    block(head,s*3.11,34.99,-20.46,.59,.47,2.66,'chest',-12)
    for ex,ey,z,w,h,d,c in [(3.15,34,-20.47,.44,1.79,2.53,'lash'),(3.4,33.96,-20.57,.14,1.46,1.95,'eye'),(3.51,34.12,-20.68,.1,1.15,.85,'lash'),(3.59,34.43,-20.99,.1,.47,.49,'glint'),(3.54,33.47,-20.49,.09,.27,1.14,'iris')]:
        block(eyes,s*ex,ey,z,w,h,d,c,-7)
    block(head,s*3.23,34.86,-20.44,.45,.24,2.71,'lash',-7)
    block(head,s*3.24,33.13,-20.43,.34,.19,2.34,'lid',4)
    ear=bone('ear_'+name,[s*1.98,36,-16.95],'head')
    block(ear,s*2.3,37.83,-16.95,1.47,3.92,1.59,'coat',-9,-s*14)
    block(ear,s*2.42,38.2,-17.69,.85,2.43,.25,'rose',-9,-s*14)
    block(ear,s*2.78,39.77,-16.61,.94,1.03,1.09,'pearl',-9,-s*14)
horn=bone('horn',[0,36,-21],'head')
horn['rotation']=[39,0,0]
for i in range(15):
    w=2.06-.127*i
    cube(horn,[-w/2,35.48+i*.81,-21-w/2],[w,.86,w],'gold' if i in (0,2,6,10) else 'ivory',[0,i*27,0],[0,36,-21])
mane=bone('mane',[0,36,-15],'neck')
for j in range(6):
    block(neck,0,36-j*1.76,-14+j*1.25,4.4,4.25,4.9,'silver',32)
for s in [-1,1]:
    for j in range(6):
        for i in range(6+j%3):
            X=s*(2.1+min(i,2)*1.13+j*.16+.59*math.sin(i*1.55+j))
            Y=37.42-j*1.55-i*1.77
            Z=-16+j*1.82+i*.71+.82*math.sin(i*1.25+j)
            block(mane,X,Y,Z,2.69-i*.21,4.52,3.94-i*.29,['pearl','pearl','rose','rose','silver','silver','shadow','silver','shadow'] [i+j%2],19+22*math.cos(i+j),-s*13 if i==0 else s*6)
for s in [-1,1]:
    block(head,s*1.79,36.64,-21.47,1.67,1.74,3.49,'rose',29,s*12)
    block(head,s*2.15,35.91,-22.29,1.24,1.54,2.53,'silver',42,s*15)
for j in range(3):
    block(head,(j-1)*1.25,37.14-j*.38,-19.42,1.81,2,4.86,'silver' if j==1 else 'pearl',13+j*6,7)
tail=bone('tail',[0,24,12],'body')
tip=bone('tail_tip',[0,15,20],'tail')
for j in range(-4,5):
    for i in range(9-abs(j)%4):
        X=j*(.64+.07*i)+.6*math.sin(i*1.14+j)
        Y=24-i*2.39-abs(j)*.34
        Z=13.45+7*(1-math.exp(-i*.59))+i*.42+1.15*math.cos(j*2+i*.82)
        block(tail if i<4 else tip,X,Y,Z,2.69-i*.15,5.51,5.1-.29*i,['pearl','rose','silver','shadow'][min(3,(i+abs(j)%3)//3)],48*math.exp(-i*.45)+10*math.cos(i+j))
for name,s,z in [('front_l',-1,-9),('front_r',1,-9),('hind_l',-1,9.7),('hind_r',1,9.7)]:
    hind=name.startswith('hind')
    X=s*3.94
    leg=bone(name,[X,18,z],'body')
    lower=bone(name+'_cannon',[X,9.25,z],name)
    foot=bone(name+'_hoof',[X,2,z],name+'_cannon')
    block(leg,X,18.55,z,4.34 if hind else 3.94,10.36,7.44 if hind else 5.84,'coat',-12 if hind else 9)
    block(leg,X,13.2,z,3.18,7.71,4.21 if hind else 3.52,'coat',13 if hind else -5)
    block(lower,X,9.34,z,2.92,2.88,3.36,'chest')
    block(lower,X,5.93,z,2.32,6.91,2.45,'coat')
    block(lower,X,2.91,z+.19,2.78,2.24,2.99,'silver',-10)
    block(foot,X,1.49,z-.16,2.93,1.63,3.13,'hoof')
    block(foot,X,.65,z-.38,3.26,1.3,3.75,'hoof')
    block(foot,X,.19,z-.36,3.33,.38,3.83,'lash')
saddle=bone('saddle',[0,26,0],'body')
block(saddle,0,26.19,.47,11.44,.68,8.25,'silver')
block(saddle,0,26.69,.55,8.34,.66,7.4,'leather')
for s in [-1,1]:
    block(saddle,0,27.15,.55+s*3.4,8.1,.95,1.23,'binding')
    block(saddle,s*5.61,22.64,.55,.49,7.24,2.3,'leather')
    block(saddle,s*5.88,19.65,.55,.38,1.55,1.64,'gold')
assert y+height<384

def write(name,obj):
    path=ROOT/name
    path.parent.mkdir(parents=True,exist_ok=True)
    path.write_text(json.dumps(obj,indent=2)+"\n",encoding="utf-8")
write("geo/unicorn.geo.json",{"format_version":"1.12.0","minecraft:geometry":[{"description":{"identifier":"geometry.witchersbestiary.unicorn","texture_width":SIZE,"texture_height":SIZE,"visible_bounds_width":6,"visible_bounds_height":6,"visible_bounds_offset":[0,1.57,0]},"bones":bones}]})
path=ROOT/"textures/entity/unicorn.png"
path.parent.mkdir(parents=True,exist_ok=True)
atlas.save(path)
glow.save(path.with_name("unicorn_glowmask.png"))
clips={}
def clip(name,length,tracks,loop=True):
    clips["animation.unicorn."+name]=dict(loop=loop,animation_length=length,bones=tracks)
def rot(keys): return {"rotation":{str(t):v for t,v in keys}}
def motion(channel, keys):
    return {channel: {str(t): {"post": v, "lerp_mode": "catmullrom"} for t, v in keys}}

clip("idle", 6, {
    "eyes": motion("scale", [(t,[1,h,1]) for t,h in [(0,1),(2,1),(2.09,.055),(2.2,1),(5,1),(5.09,.08),(5.21,1),(6,1)]]),
    "neck": motion("rotation", [(0,[0,0,0]),(1.5,[1.3,-2,.4]),(3.1,[9,7,0]),
                                (4.6,[.5,2,-.4]),(6,[0,0,0])]),
    "body": motion("scale", [(0,[1,1,1]),(1.5,[1.013,1,1.008]),(3,[1,1,1]),
                             (4.5,[1.013,1,1.008]),(6,[1,1,1])]),
    "ear_left": motion("rotation", [(0,[0,0,0]),(1.1,[0,0,0]),(1.36,[8,-12,0]),
                                      (1.7,[0,0,0]),(6,[0,0,0])]),
    "ear_right": motion("rotation", [(0,[0,0,0]),(3.5,[0,0,0]),(4,[-7,9,1]),
                                       (4.6,[0,0,0]),(6,[0,0,0])]),
})
for gait, length, reach, step_height, contact, phases in [
    ("walk", .91, 6.7, 3.3, .60, (0,.5,.75,.25)),
    ("run", .59, 8.7, 5.8, .39, (.52,.69,0,.19)),
]:
    tracks = {}
    run = gait == "run"

    def bob(t):
        return .85 * (1 - math.cos(math.tau*(t-.12))) / 2 if run else .24 * (1-math.cos(math.tau*2*t))/2

    samples = [(round(length*i/24,5), i/24) for i in range(25)]
    for name, phase in zip(("front_l","front_r","hind_l","hind_r"), phases):
        angles = [[], [], []]
        hip_offsets = {}
        for time, t in samples:
            cycle = (t+phase)%1
            swing = max(0, (cycle-contact)/(1-contact))
            z = reach*(2*cycle/contact-1) if cycle < contact else reach*math.cos(math.pi*swing)
            lift = step_height * math.sin(math.pi*swing)**2
            drop = 16 + bob(t) - lift
            upper, lower = 8.75, 7.25
            # Solve for both joints from a hoof target. Arc reach clamps at full extension.
            # Keep the hoof height at contact by allowing a little shoulder/hip travel.
            solved_drop = min(drop, math.sqrt((upper+lower-.01)**2-z*z))
            hip_offsets[str(time)] = [0, round((solved_drop-drop)*SCALE,3), 0]
            drop = solved_drop
            distance = math.hypot(z,drop)
            bend = math.acos((distance**2-upper**2-lower**2)/(2*upper*lower))
            if name.startswith("hind"):
                bend = -bend
            thigh = math.atan2(z,drop)-math.atan2(lower*math.sin(bend),upper+lower*math.cos(bend))
            hoof = -thigh-bend + math.radians(12)*math.sin(math.tau*swing)
            for keys, angle in zip(angles, [thigh,bend,hoof]):
                keys.append((time,[round(math.degrees(angle),3),0,0]))
        for suffix, keys in zip(("", "_cannon", "_hoof"), angles):
            tracks[name+suffix] = rot(keys)
        tracks[name]["position"] = hip_offsets
    tracks["body"] = {"position": {str(time): [0,round(bob(t)*SCALE,3),0] for time,t in samples}}
    tracks["neck"] = motion("rotation", [(0,[1,0,0]),(length*.3,[-6 if run else -2,0,0]),
                                          (length*.72,[3 if run else 1,0,0]),(length,[1,0,0])])
    clip(gait,length,tracks)
clip("hair", 3.6, {
    "mane": motion("rotation", [(0,[0,0,-1]),(.9,[2,2,.8]),(2.2,[-1,-1,1.6]),(3.6,[0,0,-1])]),
    "tail": motion("rotation", [(0,[0,-5,0]),(1.4,[-2,5,2]),(2.3,[2,3,-1]),(3.6,[0,-5,0])]),
    "tail_tip": motion("rotation", [(0,[0,-2,1]),(.65,[2,-4,0]),(1.9,[-2,6,1]),(3.6,[0,-2,1])]),
})
clip("heal",1.25,{"head":rot([(0,[0,0,0]),(.48,[-14,0,0]),(.85,[-14,0,0]),(1.25,[0,0,0])])},False)
clip("tame",1.35,{"head":rot([(0,[0,0,0]),(.45,[12,7,1]),(.85,[-7,-4,0]),(1.35,[0,0,0])])},False)
write("animations/unicorn.animation.json",{"format_version":"1.8.0","animations":clips})
