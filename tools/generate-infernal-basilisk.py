"""Generate the Infernal Basilisk's GeckoLib assets and matching editable Blockbench project."""
import base64
import copy
import io
import json
import math
from pathlib import Path
import random
import re
import sys
from uuid import NAMESPACE_URL, uuid5

from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "src/main/resources/assets/witchersbestiary"
ART = ROOT / "art_source/infernal_basilisk"
SIZE = 512
FACES = ("north", "south", "east", "west", "up", "down")
HINDQUARTERS_SHIFT = 11
TILE = 24
CELL = TILE * 4

PALETTE = {
    "basalt": (52,44,48), "plate": (79,62,64), "seam": (96,49,39),
    "belly": (121,85,65), "bone": (174,148,115), "horn": (126,61,47),
    "claw": (53,44,42), "mouth": (103,39,49), "tongue": (152,57,71),
    "throat": (23,12,20), "eye": (239,137,19), "leather": (71,43,30),
    "metal": (127,110,79), "scale": (70,49,48), "heat": (109,50,35),
}
CELLS = {name: (i%5*CELL,i//5*CELL) for i,name in enumerate(PALETTE)}
rng = random.Random(2303)
texture = Image.new("RGBA",(SIZE,SIZE))
glow = Image.new("RGBA",(SIZE,SIZE))
for name, rgb in PALETTE.items():
    ox,oy=CELLS[name]
    for y in range(CELL):
        for x in range(CELL):
            u,v=x%TILE,y%TILE
            shade=rng.randint(-5,5)
            if name in {"basalt","plate","scale","seam","belly","heat"}:
                row=v//6
                edge=abs((u+4*(row%2))%8-4)
                shade+=-18 if edge==4 or v%6==0 else 10-v%6
            elif name in {"bone","horn","claw"}:
                shade+=9-v+u%5*2
            color=tuple(max(0,min(255,c+shade)) for c in rgb)
            luminous=False
            if name=="heat" and abs(u-(6+v//2+(3 if v>12 else 0)))==0 and 3<v<21:
                color=(227,83+v,25)
                luminous=True
            if name=="eye":
                pupil=((u-11.5)/4.0)**2+((v-11.5)/8.0)**2<1
                iris=((u-11.5)/11)**2+((v-11.5)/11)**2<1
                color=(19,10,15) if pupil else (242,max(95,181-6*abs(u-11)),31) if iris else (63,29,24)
                if (u-8)**2+(v-7)**2<5:color=(255,232,157)
                luminous=iris and not pupil
            texture.putpixel((ox+x,oy+y),(*color,255))
            if luminous:glow.putpixel((ox+x,oy+y),(*color,210))
bones = {}
labels = {}
clips = {}


def bone(name, pivot, parent=None):
    bones[name] = {"name": name, "pivot": pivot, "cubes": []}
    if parent:
        bones[name]["parent"] = parent


def part(group, label, center, size, material, rotation=None, pivot=None, faces=None):
    origin = [round(c - d / 2, 3) for c, d in zip(center, size)]
    uv = {}
    for i, side in enumerate(FACES):
        color = (faces or {}).get(side, material)
        x, y = CELLS[color]
        uv[side] = {"uv": [x + (i % 4) * TILE, y + (i // 4) * TILE], "uv_size": [TILE, TILE]}
    cube = {"origin": origin, "size": size, "uv": uv}
    if rotation:
        cube.update(rotation=rotation, pivot=pivot or center)
    labels[group, len(bones[group]["cubes"])] = label
    bones[group]["cubes"].append(cube)


def shaft(group, label, start, end, width, depth, material, overlap=0):
    """A volume along its anatomical axis, with joint overlap at both ends."""
    dx, dy, dz = [b-a for a,b in zip(start,end)]
    length = math.sqrt(dx*dx + dy*dy + dz*dz)
    pitch = math.degrees(math.atan2(dy, math.hypot(dx,dz)))
    yaw = math.degrees(math.atan2(dx,dz))
    center = [(a+b)*.5 for a,b in zip(start,end)]
    part(group,label,center,[width,depth,round(length+overlap,3)],material,
         [round(pitch,3),round(yaw,3),0])


def mass(group, label, center, size, material, roll=0, highlight=None):
    # Two interlocking cross sections bevel the side walls without adding surface plates.
    w,h,d = size
    part(group,label,center,[w*.81,h,d*.89],material,[0,0,roll] if roll else None)
    part(group,label+" flanks",center,[w,h*.78,d*.84],material,[0,0,roll] if roll else None)
    part(group,label+" taper",center,[w*.69,h*.75,d],highlight or material,[0,0,roll+19])



bone("root",[0,0,0])
bone("body",[0,17,0],"root")
bone("chest",[0,18,-13],"body")
bone("breast",[0,14,-11],"chest")
bone("pelvis",[0,16,16+HINDQUARTERS_SHIFT],"body")
bone("neck",[0,19,-20],"chest")
bone("look",[0,19,-29],"neck")
bone("head",[0,19,-29],"look")
bone("jaw",[0,17,-31],"head")
bone("saddle",[0,25,2],"body")
bone("seat_crest",[0,25,2],"body")
mass("body","ribcage transition",[0,19,-3],[21,13,24],"basalt",highlight="plate")
mass("body","narrow lumbar armor",[0,18.8,15],[17.5,11.7,24],"basalt",highlight="plate")
mass("chest","shoulder shield",[0,18,-11.5],[25.5,15.5,23],"basalt",highlight="plate")
mass("breast","ribbed underside",[0,14,-7],[15.5,8.5,28],"belly")
mass("body","rising lower abdomen",[0,15.1,13.5],[13.4,7.4,20],"belly",highlight="scale")
mass("pelvis","sacral armor",[0,16,18+HINDQUARTERS_SHIFT],[21,13.5,18],"basalt",highlight="plate")
shaft("neck","sloping neck",[0,19,-18],[0,18,-31],16,13,"scale",6)
shaft("neck","ventral neck",[0,14,-19],[0,14,-31],11,6,"belly",4)
mass("head","rear skull",[0,20,-31],[16,11,12],"basalt",highlight="plate")
shaft("head","broad upper maxilla",[0,19.8,-33],[0,19.1,-41.5],11.7,4.7,"bone",2.2)
part("head","short armored muzzle tip",[0,18.7,-42.4],[10.1,3.7,4.5],"bone")
part("head","darker scale cap",[0,19.3,-43.95],[8.1,2.55,2.2],"plate")
part("head","palate",[0,16.3,-38],[10.8,1.6,11],"mouth")
part("head","deep throat",[0,15,-30.8],[9,5,3.5],"throat")
part("jaw","hinge core",[0,16,-31],[11,3.5,5],"scale")
shaft("jaw","lower mandible",[0,14.7,-31],[0,14.25,-41.6],10,2.85,"bone",2.4)
part("jaw","mandibular chin",[0,14.35,-42.3],[8.9,2.55,2.55],"scale")
part("jaw","inner floor",[0,15.5,-37],[8.7,1.25,10],"mouth")
shaft("jaw","thick tongue",[0,16.0,-32.7],[0,15.8,-40],4.4,1.65,"tongue",1)
part("jaw","tongue tip",[0,15.8,-40.45],[2.9,1.18,2.6],"tongue",[7,0,0])
for side,sign in (("left",-1),("right",1)):
    def at(x,y,z): return [sign*x,y,z]
    lid="lid_"+side
    bone(lid,at(7.18,22.5,-35.5),"head")
    eye_face="west" if sign>0 else "east"
    part("head","ocular socket",at(6.6,21,-35),[2,3.1,4.55],"claw",[0,sign*32,0])
    part("head","amber iris",at(7.48,21,-35.54),[.34,2.28,3.35],"claw",[0,sign*32,0],faces={eye_face:"eye"})
    part(lid,"upper eyelid",at(7.73,21,-35.7),[.34,2.55,3.85],"plate",[0,sign*32,0])
    shaft("head","swept brow",at(5.35,21.7,-39.7),at(8.1,23.9,-31.6),2.6,2.05,"bone",1)
    part("head","nostril",at(5.05,19.45,-42.95),[.42,.88,1.53],"claw",[0,sign*12,0])
    shaft("head","cheek shield",at(7.4,18,-35.7),at(8.0,18.9,-28.8),2.4,2.25,"seam",1)
    shaft("head","cheek blade",at(7,22,-32),at(10,23.5,-27),2.3,2.5,"horn",.6)
    part("head","fixed inner cheek",at(4.7,15.8,-31.25),[1.5,4.2,4.2],"mouth")
    shaft("jaw","inner mandibular wall",at(4.4,16.2,-31.1),at(3.85,15.3,-42),1.65,1.64,"mouth",.7)
    for i in range(5):
        z=-42+i*2.05
        x=3.2+i*.28
        shaft("head","upper fang",at(x,16.9,z),at(x-.13,14.75+i*.12,z+.36),1.10-i*.09,.94-i*.07,"bone",.15)
    for i in range(4):
        z=-40.9+i*2.16
        shaft("jaw","lower tooth",at(3.2+i*.31,15.5,z),at(3.08+i*.31,16.6-i*.12,z+.35),.77,.79,"bone",.2)
    for i in range(4):
        shaft("neck","overlapping neck scute",at(5.8,23.1-i*1.6,-27+i*.55),
              at(8.8-i*.17,23.9-i*1.55,-19+i*.65),2.5,1.7,"plate" if i%2==0 else "seam",.6)
    for row,(group,z) in enumerate((("chest",-15),("body",-5),("body",5),("body",15),("pelvis",15+HINDQUARTERS_SHIFT))):
        for ring in range(3):
            waist = 1.85 if z >= 5 and group == "body" else .55
            x=5.5+ring*(2.8-waist*.52)
            shaft(group,"scute over flank",at(x,25.4-ring*2.35,z-4.8),
                  at(x+.6,24-ring*2.4,z+4.3),4.1,2.15,("plate","basalt","heat")[(row+ring)%3],1.75)
        part(group,"lower flank rib",at(9.6-waist,15.35,z),[3.2,2.6,8.4],"scale",[0,0,sign*22])
    for limb,parent,z,x in (("front","chest",-13,10),("hind","pelvis",17+HINDQUARTERS_SHIFT,8.9)):
        upper,lower,paw=(f"{limb}_{joint}_{side}" for joint in ("leg","shin","paw"))
        hip=at(x,17.5,z)
        elbow=at(x+4.1,9.2,z+(5.1 if limb=="front" else -4.7))
        wrist=at(x+5.0,2.4,z+(0.4 if limb=="front" else 2.7))
        bone(upper,hip,parent);bone(lower,elbow,upper);bone(paw,wrist,lower)
        shaft(upper,"muscular upper limb",hip,elbow,8,7.3,"basalt",3.4)
        shaft(upper,"ridged shoulder plate",at(x+2.9,18.25,z-2),at(x+6.0,13.1,z+1.8),5.3,4.6,"heat",1.6)
        shaft(lower,"jointed shin",elbow,wrist,4.7,4.6,"scale",3.35)
        mass(paw,"broad pad",wrist,[6.8,4.4,6.3],"belly")
        for toe in range(4):
            tx=x+5.0+(toe-1.5)*1.43
            zt=wrist[2]-3.3+abs(toe-1.5)*.24
            shaft(paw,"armored digit",at(tx,1.85,wrist[2]-.7),at(tx,1.34,zt),1.62,1.88,"bone",.8)
            shaft(paw,"hooked claw",at(tx,1.55,zt),at(tx,.46,zt-1.35),1.13,1.27,"claw",.3)
    part("saddle","saddle side skirt",at(7,22.3,2),[2.8,6.3,10.1],"leather",[0,0,sign*15])
    part("saddle","bronze strap buckle",at(8.65,22.5,1),[.48,2.15,2.15],"metal")
part("saddle","rider seat",[0,25.5,2],[16,2.05,12.2],"leather")
part("saddle","raised saddle cantle",[0,26.45,7.1],[13.1,2.2,2.1],"leather",[22,0,0])

for i,(group,y,z,size) in enumerate((
    ("head",25,-32,5),("neck",25,-24,6),("chest",26,-15,7),
    ("chest",27,-7,7.35),("seat_crest",26,1,7),("seat_crest",25,9,6.7),("body",25,18,6.5),("pelvis",24,17+HINDQUARTERS_SHIFT,6.2)
)):
    shaft(group,"rooted dorsal crest",[0,y-1,z-2],[0,y+size*.62,z+1.2],4.25-i*.12,3.5,"horn",1.65)
    shaft(group,"swept crest blade",[0,y+size*.42,z+.2],[0,y+size*.93,z+3.9],2.55-i*.11,2.45,"horn",1.2)
    shaft(group,"crest point",[0,y+size*.81,z+3.1],[0,y+size,z+5.3],1.25,1.45,"horn",.7)
    shaft(group,"dark crest root",[0,y-1.7,z-2.8],[0,y+size*.46,z+1],5.05,4.1,"plate",1.3)

tail_pivots=[[x,y,z+HINDQUARTERS_SHIFT] for x,y,z in ((0,16,22),(0,12,37),(0,9,51),(0,8,64),(0,8.5,74))]
for i in range(4):
    group=f"tail_{i}"
    start,end=tail_pivots[i:i+2]
    bone(group,start,"pelvis" if i==0 else f"tail_{i-1}")
    shaft(group,"tapered tail muscle",start,end,13-i*2.8,9.6-i*1.95,"basalt",6.7-i)
    for j in range(2):
        pos=[a+(b-a)*(.10+j*.43) for a,b in zip(start,end)]
        w=10.6-i*2.2-j*.83
        part(group,"overlapping tail scale",[0,pos[1]+(4.1-i*.85),pos[2]],[w,2.6-i*.32,6.3-i*.53],"plate",[12,0,0])
        shaft(group,"tail spike",[0,pos[1]+2,pos[2]],
              [0,pos[1]+10.2-i*1.62,pos[2]+4.5-i*.42],3.4-i*.54,2.85-i*.48,"horn",.9)
def clip(name, ticks, loop=False):
    clips[name] = {"animation_length": ticks / 20, "loop": loop, "bones": {}}
    return clips[name]["bones"]


def track(animation, name, points, channel="rotation"):
    animation.setdefault(name, {})[channel] = {
        f"{tick / 20:g}": value for tick, value in sorted(points.items())
    }


def pose(animation, frames):
    for name, points in frames.items():
        track(animation, name, points)


def wave(clip_data, length, speed, water=False):
    q=length/4
    for side, sign in (("left",1),("right",-1)):
        for limb, phase in (("front",0),("hind",2)):
            for joint, factor in (("leg",1),("shin",.75),("paw",.47)):
                values={}
                for i in range(5):
                    stride=math.sin((i+phase)*math.pi/2)*sign
                    lift=max(0,math.cos((i+phase)*math.pi/2)*sign)
                    pitch=speed*(stride if joint=="leg" else lift*factor if joint=="shin" else -stride*factor)
                    values[q*i]=[round(pitch,3),0,0]
                track(clip_data,f"{limb}_{joint}_{side}",values)
    track(clip_data,"body",{0:[0,0,0],q:[1,0,2],3*q:[-1,0,-2],length:[0,0,0]})
    track(clip_data,"neck",{0:[0,0,0],q:[1,3,0],3*q:[-1,-3,0],length:[0,0,0]})
    track(clip_data,"body",{0:[0,0,0],q:[0,.42 if water else .62,0],2*q:[0,0,0],3*q:[0,.42 if water else .62,0],length:[0,0,0]},"position")

def grounded_gait(data, length, running):
    stance = .60 if running else .65
    reach, clearance = (9.2,6.1) if running else (8.1,4.3)
    samples = 32
    phases = (.0,.19,.49,.70) if running else (.0,.25,.50,.75)
    limbs = ("hind_left","front_left","hind_right","front_right")
    for limb, offset in zip(limbs, phases):
        region, side = limb.split("_")
        names = [f"{region}_{joint}_{side}" for joint in ("leg","shin","paw")]
        hip,knee,paw = (bones[name]["pivot"] for name in names)
        upper_y,upper_z = knee[1]-hip[1],knee[2]-hip[2]
        lower_y,lower_z = paw[1]-knee[1],paw[2]-knee[2]
        upper_length = math.hypot(upper_y,upper_z)
        lower_length = math.hypot(lower_y,lower_z)
        upper_bind = math.atan2(upper_z,-upper_y)
        knee_bind = math.atan2(lower_z,-lower_y)-upper_bind
        keys = [{},{},{}]
        for sample in range(samples+1):
            fraction = (sample % samples)/samples
            phase = (fraction+offset)%1
            if phase < stance:
                offset_z = reach*(2*phase/stance-1)
                lift = 0
                toe = 0
            else:
                swing = (phase-stance)/(1-stance)
                offset_z = reach*(1-2*swing*swing*(3-2*swing))
                lift = clearance*math.sin(math.pi*swing)**1.2
                toe = 12*math.sin(math.tau*swing)
            _, body_y, roll = gait_weight(fraction,running)
            dy = paw[1]-hip[1]+lift-body_y-paw[0]*math.sin(math.radians(roll))
            dz = paw[2]-hip[2]+offset_z
            cosine = (dy*dy+dz*dz-upper_length**2-lower_length**2)/(2*upper_length*lower_length)
            bend = math.copysign(math.acos(max(-.97,min(.99,cosine))),knee_bind)
            aim = math.atan2(dz,-dy)-math.atan2(lower_length*math.sin(bend),
                                               upper_length+lower_length*math.cos(bend))
            femur, shin = math.degrees(aim-upper_bind), math.degrees(bend-knee_bind)
            for channel, pitch in zip(keys, (femur,shin,toe-femur-shin)):
                channel[length*sample/samples] = [round(pitch,3),0,0]
        for name, channel in zip(names, keys):
            track(data,name,channel)
    weights = {length*i/16:gait_weight((i%16)/16,running) for i in range(17)}
    track(data,"body",{t:[round(x,3),round(y,3),0] for t,(x,y,_) in weights.items()},"position")
    track(data,"body",{t:[0,0,round(roll,3)] for t,(_,_,roll) in weights.items()})
    track(data,"neck",{t:[4 if running else 0,round(-x*3,3),round(-roll*.64,3)]
                      for t,(x,_,roll) in weights.items()})
    track(data,"head",{t:[round(-x*2,3),0,0] for t,(x,_,_) in weights.items()})


def gait_weight(fraction, running):
    angle = math.tau*fraction
    x = (.8 if running else .62)*math.sin(angle)
    y = (-1.33 if running else -1.02)+(.52 if running else .24)*math.cos(angle*2)
    roll = (2.8 if running else 2.1)*math.sin(angle-.28)
    return x,y,roll


def tail_wave(data,length,excursion):
    q=length/4
    for i in range(4):
        angles=[round(excursion*math.sin(n*math.pi/2-i*.61),3) for n in range(4)]
        angles.append(angles[0])
        track(data,f"tail_{i}",{q*n:[2 if i==3 else 0,a,0] for n,a in enumerate(angles)})

def locomotion_tail(data, length, amplitude, idle):
    # Interleaved harmonics produce asymmetric pauses in idle and a travelling wave in gait.
    samples = 40 if idle else 16
    for segment in range(4):
        travel = segment * .64
        strength = amplitude * (.24 + segment * .255)
        keys = {}
        for sample in range(samples + 1):
            angle = math.tau * (sample % samples) / samples
            if idle:
                phase = 2*angle + .38*math.sin(angle) - travel
                yaw = strength*(.73*math.sin(phase) + .27*math.sin(3*angle-travel*1.4+.8))
            else:
                phase = angle - travel
                yaw = strength*(.9*math.sin(phase) + .1*math.sin(2*phase+.45))
            pitch = amplitude*(.095 + segment*.041)*math.sin(phase+.6) + (1.8 if segment == 3 else 0)
            keys[length*sample/samples] = [round(pitch,3),round(yaw,3),0]
        track(data,f"tail_{segment}",keys)


for name,length,stride,tail_amplitude in (
    ("idle",144,0,13.4),("mounted_idle",144,0,10.0),("walk",26,19,17.0),("run",17,29,21.0),
    ("mounted_move",23,22,13.6),("lava_swim",28,22,10.5),("lava_idle",152,0,8.8),("taming",42,0,3.0)
):
    data=clip(name,length,True)
    locomotion_tail(data,length,tail_amplitude,stride==0)
    if stride:
        if name in {"walk","run"}:
            grounded_gait(data,length,name=="run")
        else:
            wave(data,length,stride,name=="lava_swim")
    else:
        track(data,"neck",{0:[0,0,0],length*.22:[-2,3,0],length*.65:[1,-3,0],length:[0,0,0]})
        track(data,"jaw",{0:[0,0,0],length*.38:[4 if name=="taming" else 1.7,0,0],length:[0,0,0]})
        if name=="taming":track(data,"body",{0:[0,-1.25,0],21:[0,-1.7,0],42:[0,-1.25,0]},"position")

bite=clip("bite",26)
pose(bite,{
 "body":{0:[0,0,0],7:[-6,0,2],12:[5,0,-2],17:[2,0,0],26:[0,0,0]},
 "neck":{0:[0,0,0],7:[-13,0,0],12:[16,0,0],17:[5,0,0],26:[0,0,0]},
 "head":{0:[0,0,0],9:[-9,0,0],12:[-8,0,0],26:[0,0,0]},
 "jaw":{0:[0,0,0],6:[12,0,0],10:[38,0,0],12:[0,0,0],26:[0,0,0]},
 "tail_0":{0:[0,0,0],8:[4,-6,0],12:[-3,10,0],26:[0,0,0]},
})
track(bite,"neck",{0:[0,0,0],7:[0,.5,1.8],12:[0,-.2,-3.4],17:[0,0,-1.6],26:[0,0,0]},"position")
for side,sign in (("left",1),("right",-1)):
    track(bite,"front_leg_"+side,{0:[0,0,0],8:[12,0,sign*4],12:[-17,0,0],26:[0,0,0]})

sweep=clip("tail",28)
pose(sweep,{
 "body":{0:[0,0,0],8:[-2,-14,6],14:[3,19,-7],19:[0,10,-2],28:[0,0,0]},
 "pelvis":{0:[0,0,0],8:[0,-18,0],14:[0,12,0],19:[0,6,0],28:[0,0,0]},
 "neck":{0:[0,0,0],8:[5,17,0],14:[8,-25,0],28:[0,0,0]},
 "tail_0":{0:[0,0,0],8:[7,-42,0],14:[8,9,0],19:[4,28,0],28:[0,0,0]},
 "tail_1":{0:[0,0,0],8:[5,-24,0],14:[2,11,0],19:[3,24,0],28:[0,0,0]},
 "tail_2":{0:[0,0,0],8:[5,-16,0],14:[2,13,0],19:[2,18,0],28:[0,0,0]},
 "tail_3":{0:[0,0,0],8:[0,-11,0],14:[0,15,0],21:[0,16,0],28:[0,0,0]},
 "hind_leg_left":{0:[0,0,0],8:[-6,0,12],14:[9,0,-4],28:[0,0,0]},
 "hind_leg_right":{0:[0,0,0],8:[10,0,-2],14:[-7,0,-9],28:[0,0,0]},
})

for name,length in (("threat",23),("roar",32)):
    data=clip(name,length)
    pose(data,{
      "body":{0:[0,0,0],5:[7,0,0],11:[-13,0,0],length-6:[-8,0,0],length:[0,0,0]},
      "neck":{0:[0,0,0],6:[10,0,0],11:[-14,0,0],length-6:[-8,0,0],length:[0,0,0]},
      "head":{0:[0,0,0],11:[-4,0,0],length:[0,0,0]},
      "jaw":{0:[0,0,0],6:[15,0,0],11:[61,0,0],length-6:[51,0,0],length:[0,0,0]},
      "tail_0":{0:[0,0,0],11:[10,5,0],length:[0,0,0]},
    })
    for side, sign in (("left",1),("right",-1)):
        track(data,"front_leg_"+side,{0:[0,0,0],8:[-12,0,sign*11],length-7:[-8,0,sign*8],length:[0,0,0]})
hurt=clip("hurt",8)
track(hurt,"body",{0:[0,0,0],3:[-4,0,7],8:[0,0,0]})
track(hurt,"neck",{0:[0,0,0],3:[-7,-9,0],8:[0,0,0]})
death=clip("death",20)
track(death,"root",{0:[0,0,0],7:[0,0,13],17:[0,0,79],20:[0,0,79]})
track(death,"root",{0:[0,0,0],7:[0,4,0],17:[0,16.8,0],20:[0,16.8,0]},"position")
track(death,"jaw",{0:[0,0,0],11:[19,0,0],20:[9,0,0]})
track(death,"neck",{0:[0,0,0],10:[8,7,0],20:[12,11,0]})
tail_wave(death,20,4)
def uid(name):
    return str(uuid5(NAMESPACE_URL, "witchersbestiary:infernal_basilisk/" + name))


def reflection(vector):
    return [-vector[0], vector[1], vector[2]]


def rotation_reflection(vector):
    return [-vector[0], -vector[1], vector[2]]


elements = []
groups = {}
bb_animations = []
for key, data in bones.items():
    group = {"name": key, "uuid": uid(key), "origin": reflection(data["pivot"]),
             "rotation": [0,0,0], "children": [], "isOpen": False}
    groups[key] = group
    if "parent" in data:
        groups[data["parent"]]["children"].append(group)
    for i, cube in enumerate(data["cubes"]):
        x, y, z = cube["origin"]
        w, h, depth = cube["size"]
        element = {"name":labels[key,i],"uuid":uid(f"{key}/{i}"),"type":"cube",
                   "from":[-x-w,y,z],"to":[-x,y+h,z+depth],
                   "origin":reflection(cube.get("pivot",data["pivot"])),
                   "rotation":rotation_reflection(cube.get("rotation",[0,0,0])),
                   "box_uv":False,"autouv":0,"faces":{}}
        for face, mapping in cube["uv"].items():
            u, v = mapping["uv"]
            du, dv = mapping["uv_size"]
            element["faces"][face] = {"uv":[u+du,v+dv,u,v] if face in {"up","down"} else [u,v,u+du,v+dv],
                                      "texture":0}
        elements.append(element)
        group["children"].append(element["uuid"])

for name, details in clips.items():
    title = "animation.infernal_basilisk." + name
    animators = {}
    for key, channels in details["bones"].items():
        frames = []
        for channel, points in channels.items():
            for time, value in points.items():
                coordinates = rotation_reflection(value) if channel=="rotation" else reflection(value)
                frames.append({"channel":channel,"data_points":[dict(zip("xyz",coordinates))],
                               "time":float(time),"interpolation":"linear",
                               "uuid":uid(f"{name}/{key}/{channel}/{time}")})
        animators[uid(key)] = {"name":key,"type":"bone","keyframes":frames}
    loop = "loop" if details["loop"] else "hold" if name=="death" else "once"
    bb_animations.append({"name":title,"uuid":uid(title),"loop":loop,"length":details["animation_length"],
                          "snapping":20,"animators":animators})

png = io.BytesIO()
texture.save(png, format="PNG", optimize=True)
png_data = png.getvalue()
glow_png = io.BytesIO()
glow.save(glow_png, format="PNG", optimize=True)
bb = {"meta":{"format_version":"4.10","model_format":"bedrock","box_uv":False},
      "name":"Infernal Basilisk Reforged","model_identifier":"infernal_basilisk","visible_box":[16,12,2],
      "resolution":{"width": SIZE,"height": SIZE},"elements":elements,"outliner":[groups["root"]],
      "textures":[{"id":"0","uuid":uid("texture"),"name":"infernal_basilisk.png","mode":"bitmap",
                   "width":SIZE,"height":SIZE,"uv_width":SIZE,"uv_height":SIZE,
                   "source":"data:image/png;base64,"+base64.b64encode(png_data).decode("ascii")}],
      "animations":bb_animations}
geometry = {"format_version":"1.12.0","minecraft:geometry":[{
    "description":{"identifier":"geometry.infernal_basilisk","texture_width":SIZE,"texture_height":SIZE,
                   "visible_bounds_width":12,"visible_bounds_height":12,"visible_bounds_offset":[0,2,0]},
    "bones":[{k:v for k,v in data.items() if v != []} for data in bones.values()]}]}
animation = {"format_version":"1.8.0","animations":{
    "animation.infernal_basilisk."+name:details for name,details in clips.items()}}


def encoded(document):
    formatted = json.dumps(document, indent=2)
    numeric_vector = r"\[\s*(-?\d+(?:\.\d+)?(?:,\s*-?\d+(?:\.\d+)?)*)\s*\]"
    formatted = re.sub(numeric_vector, lambda match: "[" + " ".join(match[1].split()) + "]", formatted)
    return (formatted + "\n").encode()


outputs = {
    ASSETS/"geo/infernal_basilisk.geo.json": encoded(geometry),
    ASSETS/"animations/infernal_basilisk.animation.json": encoded(animation),
    ASSETS/"textures/entity/infernal_basilisk.png": png_data,
    ART/"infernal_basilisk.bbmodel": encoded(bb),
    ASSETS/"textures/entity/infernal_basilisk_glowmask.png": glow_png.getvalue(),
}
if sys.argv[1:] == ["--check"]:
    for path, data in outputs.items():
        if path.read_bytes() != data:
            raise SystemExit(f"Stale Infernal Basilisk asset: {path.relative_to(ROOT)}")
else:
    ART.mkdir(parents=True, exist_ok=True)
    for path, data in outputs.items():
        path.write_bytes(data)
print(f"{len(bones)} bones, {len(elements)} cubes, {len(clips)} clips")
