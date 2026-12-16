// Original Werewolf Reforged art. Run with Node.js from any directory.
import fs from 'node:fs';
import {deflateSync} from 'node:zlib';

const assets = new URL('../src/main/resources/assets/witchersbestiary/', import.meta.url);
const atlasSize = 512;
const colors = Buffer.alloc(atlasSize ** 2 * 4);
const glow = Buffer.alloc(colors.length);
const palette = {
    mane:[44,36,35], fur:[62,50,45], flank:[75,59,51], throat:[97,81,69],
    muzzle:[109,93,80], scar:[86,48,44], flesh:[63,31,34], nose:[29,24,24],
    ear:[80,49,47], ivory:[153,134,109], claw:[126,108,89], eye:[196,104,26],
};
const faceLight = {north:4, south:-7, west:-3, east:1, up:12, down:-14};
const bones = new Map();
const headShapes = [];
let column = 1, row = 1, rowHeight = 0;
const clamp = (n, min, max) => Math.min(max, Math.max(min, n));
function bone(name, parent, pivot) {
    bones.set(name, {name, ...(parent && {parent}), pivot, cubes: []});
}
function tile(w, h, material, face, scar, seed) {
    w = Math.ceil(w);
    h = Math.ceil(h);
    if (column + w + 1 >= atlasSize) {
        row += rowHeight + 2;
        column = 1;
        rowHeight = 0;
    }
    if (row + h + 1 >= atlasSize) throw new Error('Werewolf atlas is full');
    const base = palette[material];
    const isFur = ['mane','fur','flank','throat','muzzle'].includes(material);
    const hash = (x,y) => ((Math.imul(x + 95, 17389) ^ Math.imul(y + seed, 69481)) >>> 5) % 17;
    for (let v=0; v<h; v++) for (let u=0; u<w; u++) {
        const grainPath = u + Math.floor(v / 3) + Math.floor(1.4 * Math.sin(v / Math.max(3,h) * 3));
        const strand = Math.floor(grainPath / 2);
        const grain = isFur ? hash(strand, Math.floor(v / 4)) - 8 + hash(u, v) / 5 : hash(u,v) / 2 - 4;
        const edge = (u === 0 || u === w - 1 ? -8 : 0) + (v === 0 ? 6 : v === h - 1 ? -6 : 0);
        const across = (u+.5)/w;
        const along = (v+.5)/h;
        const muscle = Math.sin(Math.PI*across) * Math.sin(Math.PI*along);
        const ripple = (hash(strand,Math.floor(v/5))>9 && grainPath%3===0) ? 6 : -2;
        const arch = isFur ? 19*muscle + ripple - 5 : 0;
        const cut = v > 1 && v < h-1 && u - Math.floor(w * (.16 + along * .64) + Math.sin(v*.7)) >= 0
            && u - Math.floor(w * (.16 + along * .64) + Math.sin(v*.7)) < (v % 5 === 2 ? 2 : 1);
        const pigment = scar && cut ? ((v % 4 === 1) ? [151,111,96] : [101,53,51]) : base;
        const point = (column+u+(row+v)*atlasSize)*4;
        for (let ch=0; ch<3; ch++) colors[point+ch] = clamp(Math.round(
            pigment[ch] + edge + arch + grain + faceLight[face]),0,255);
        colors[point+3]=255;
        if (material === 'eye' && ['north','east','west'].includes(face)) {
            const slit = u >= Math.floor(w/2) && v >= Math.floor(h/2) - 1;
            const ember = slit ? [242,155,62] : [163,70,19];
            for (let ch=0; ch<3; ch++) colors[point+ch]=glow[point+ch]=ember[ch];
            glow[point+3]=255;
        }
    }
    const uv = {uv:[column,row], uv_size:[w,h]};
    column += w + 2;
    rowHeight = Math.max(rowHeight,h);
    return uv;
}
let seed=1;
function cube(name, origin, size, material, options={}) {
    const [x,y,z] = size;
    const {rotation, pivot, scar=false, trophy=false} = options;
    const faces = {north:[x,y], south:[x,y], east:[z,y], west:[z,y], up:[x,z], down:[x,z]};
    const uv = Object.fromEntries(Object.entries(faces)
        .map(([face, [w,h]]) => [face,tile(w,h,material,face,scar && ['north','east'].includes(face),seed++)]));
    const data = {origin,size,uv,...(rotation && {rotation,pivot})};
    bones.get(name).cubes.push(data);
    if (trophy) headShapes.push(data);
}
function head(name, origin, size, material, options={}) {
    cube(name, origin, size, material, {...options,trophy:true});
}

bone('root',null,[0,0,0]);
bone('hips','root',[0,23,1]);
bone('spine','hips',[0,25,1]);
bone('chest','spine',[0,36,0]);
bone('dorsal_mane','chest',[0,38,4]);
bone('neck','chest',[0,39,-4]);
bone('head','neck',[0,42,-7]);
bone('jaw','head',[0,40,-9]);
bone('tail','hips',[0,22,5]);
bone('tail_tip','tail',[0,15,12]);

cube('hips',[-4.4,20,-2.9],[8.8,8.2,7.2],'fur');
cube('spine',[-4.1,23.4,-3.25],[8.2,11.9,7.2],'fur');
cube('spine',[-3.65,32.5,-2.85],[7.3,8.15,6.25],'fur');
cube('spine',[-2.85,23.5,-4.75],[5.7,10.6,3.55],'throat',{scar:true});
cube('chest',[-8.3,34,-5.2],[16.6,9.5,11.3],'fur');
cube('chest',[-5.35,27.7,-4.9],[10.7,10.4,8.3],'flank');
cube('neck',[-4.35,35.6,-13.1],[8.7,9.3,15.2],'mane');
cube('neck',[-3.85,34,-12],[7.7,8.4,8.3],'throat');
for (const s of [-1,1]) {
    const side = s === 1 ? 'r' : 'l';
    const sideX = (offset,width) => s===1 ? offset : -offset-width;
    const shoulder = 'shoulder_'+side, elbow = 'elbow_'+side, hand = 'hand_'+side;
    const thigh = 'thigh_'+side, hock = 'hock_'+side, paw = 'paw_'+side;
    bone(shoulder,'chest',[s*10,40,-1.2]);
    bone(elbow,shoulder,[s*13.4,22.7,-.8]);
    bone(hand,elbow,[s*14,10.4,-3.5]);
    bone(thigh,'hips',[s*4,23.4,1]);
    bone(hock,thigh,[s*5.25,12.7,-5.2]);
    bone(paw,hock,[s*5.7,3.8,1]);
    cube('chest',[sideX(.7,7.9),33.8,-8.25],[7.9,7.7,7.8],'throat',
        {pivot:[s*6,37,-5],rotation:[-12,0,-s*12],scar:s>0});
    // The wrist enters the palm, and the same local axis roots digits and their claws.
    cube(hand,[sideX(10.3,7.3),5.5,-7.35],[7.3,7.6,6.65],'mane');
    for(let i=0;i<3;i++){
        const finger = [sideX(10.5+i*2.15,1.8),2.3+(i===1?-.55:0),-7.15+i*.48];
        const knuckle = [finger[0]+.9,6.5,finger[2]+1.2];
        const curl = [13+i*3,0,0];
        cube(hand,finger,[1.8,5.25,2.4],'fur',{rotation:curl,pivot:knuckle});
        cube(hand,[finger[0]+.2,finger[1]-2.12,finger[2]+.16],[1.37,3.23,1.6],'claw',
            {rotation:curl,pivot:knuckle});
    }
    const thumbPivot=[s*11.05,9,-5.7];
    const thumbCurl=[-15,0,-s*19];
    cube(hand,[sideX(8.7,2.65),4.3,-7.8],[2.65,5.9,3.05],'fur',{rotation:thumbCurl,pivot:thumbPivot});
    cube(hand,[sideX(8.9,1.75),2.55,-7.62],[1.75,2.9,2.05],'claw',{rotation:thumbCurl,pivot:thumbPivot});
    cube(paw,[sideX(2.15,7.15),0,-6.8],[7.15,5.15,9.7],'mane');
    for(let i=0;i<3;i++){
        const x=sideX(2.55+i*2.06,1.75);
        cube(paw,[x,0,-8.0],[1.75,2.45,3.8],'fur');
        cube(paw,[x+.13,.15,-9.6+(i===1?-.5:0)],[1.45,1.95,2.8],'claw');
    }

    // Separate flank, tendon and shoulder volumes keep light and depth readable at game distance.
    cube('spine',[sideX(2.5,2.5),25.2,-4.95],[2.5,8.65,3.6],'flank',
        {pivot:[s*3.7,31,-4],rotation:[-12,0,-s*13],scar:s>0});
    cube('chest',[sideX(5.65,3.35),32.7,-5.8],[3.35,10.1,9.25],'fur',
        {pivot:[s*7,38,-3],rotation:[0,0,-s*13]});
    // Staggered guard hairs lean back along the crest and fall along the limb.
    for(let i=0;i<4;i++){
        const x=sideX(2.3+i*1.3,2.5);
        const y=42-i*1.15;
        cube('dorsal_mane',[x,y-7.3,1+i*.32],[2.5,7.0,6.0-i*.65],i%2===0?'mane':'fur',
            {rotation:[46-i*6,0,s*(19+i*7)],pivot:[s*(5+i*1.4),y,3]});
    }

}
for(let i=0;i<5;i++){
    const y=43-i*2.5;
    cube('dorsal_mane',[-2,y-2,3+i*.72],[2.9,6.1-i*.47,5.4],'mane',
        {rotation:[54,0,0],pivot:[0,y,5+i*.72]});
}
head('head',[-5.7,38.2,-13.6],[11.4,10,9.7],'fur');
head('head',[-5.25,44.62,-16.3],[10.5,2.85,7.3],'mane');
head('head',[-4.35,39.4,-20.4],[8.7,4.05,9.6],'muzzle',{scar:true});
head('head',[-3.14,39.4,-23.9],[6.28,3.72,7.4],'muzzle',{scar:true});
head('head',[-2.77,40.45,-24.25],[5.54,2.35,2.5],'nose');
head('head',[-3.48,38.93,-22.85],[6.96,1.16,12.35],'flesh');
head('jaw',[-4.15,36.2,-20.45],[8.3,3.5,12.4],'throat');
head('jaw',[-3,38.55,-22.1],[6,.48,11.8],'flesh');
for (const s of [-1,1]){
    const x=(a,b)=>s>0?a:-a-b;
    head('head',[x(2.95,2.05),43.20,-16.33],[2.05,1.25,1.22],'eye');
    head('head',[x(1.25,4.9),44.37,-16.5],[4.9,1.36,3.5],'mane',{rotation:[0,0,s*9],pivot:[s*4,44.7,-15]});
    head('head',[x(4.4,2.25),39.7,-13.7],[2.25,6.3,7.2],'muzzle');
    for (let i=0;i<3;i++) head('head',[x(5.3,2.75),35+i*.5,-12.1+i*2.15],[1.7,6.3,2.4],
        i===0?'throat':'mane',{rotation:[15,0,-s*(19+i*5)],pivot:[s*5.7,42,-10+i*2]});
    head('head',[x(3,3.5),46,-10.2],[3.5,6.0,3.4],'mane',{rotation:[-15,0,-s*16],pivot:[s*4.6,46,-8.5]});
    head('head',[x(4,1.8),50,-9.6],[1.8,3.45,2.15],'fur',{rotation:[-15,0,-s*16],pivot:[s*4.6,46,-8.5]});
    head('head',[x(4.3,.96),52.6,-9.25],[.96,1.65,1.3],'mane',{rotation:[-15,0,-s*16],pivot:[s*4.6,46,-8.5]});
    head('head',[x(3.5,2.2),47,-10.55],[2.2,3.9,.42],'ear',{rotation:[-15,0,-s*16],pivot:[s*4.6,46,-8.5]});
    head('head',[x(2.35,1.25),35.9,-21.85],[1.25,3.85,1.72],'ivory',
        {rotation:[-12,0,0],pivot:[s*3,39.4,-21]});
    for(let i=0;i<3;i++){
        head('head',[x(3.05,1.05),37.7,-19.4+i*2.65],[1.05,1.65,1.18],'ivory');
        head('jaw',[x(2.55,1.13),38.0,-20.8+i*2.85],[1.13,i===0?1.74:1.02,1.18],'ivory');
    }
}
for(let i=0;i<4;i++) head('head',[-2.35+i*1.27,38.48,-23.1],[.99,1.02,1.2],'ivory');

const json=(path,data)=>fs.writeFileSync(new URL(path,assets),JSON.stringify(data,null,2)+'\n');
function crc32(buf){
    let crc=0xffffffff;
    for(const byte of buf){
        crc^=byte;
        for(let i=0;i<8;i++) crc=(crc>>>1)^((crc&1)?0xedb88320:0);
    }
    return (crc^0xffffffff)>>>0;
}
function png(path,pixels){
    function chunk(tag,data){
        const body=Buffer.concat([Buffer.from(tag),data]);
        const header=Buffer.alloc(4), tail=Buffer.alloc(4);
        header.writeUInt32BE(data.length);tail.writeUInt32BE(crc32(body));
        return Buffer.concat([header,body,tail]);
    }
    const header=Buffer.alloc(13);
    header.writeUInt32BE(atlasSize,0);header.writeUInt32BE(atlasSize,4);
    header[8]=8;header[9]=6;
    const lines=Buffer.alloc((atlasSize*4+1)*atlasSize);
    for(let y=0;y<atlasSize;y++) pixels.copy(lines,y*(atlasSize*4+1)+1,y*atlasSize*4,(y+1)*atlasSize*4);
    fs.writeFileSync(new URL(path,assets),Buffer.concat([Buffer.from([137,80,78,71,13,10,26,10]),
        chunk('IHDR',header),chunk('IDAT',deflateSync(lines,{level:9})),chunk('IEND',Buffer.alloc(0))]));
}
const pelvisLift = 3.8;
const kneeLift = 3.2;
const kneeHeight = 12.7;
const hipHeight = 23.4;
const ankleHeight = 3.8;

function standingRig(bone) {
    if (bone.name === 'root' || bone.name.startsWith('paw_')) return bone;
    // Leave the feet on the floor, extending each leg section between its two joints.
    // The torso, arms and head move together so their volume and proportions stay intact.
    let height = y => y + 6.5;
    if (bone.name === 'hips' || bone.name.startsWith('tail')) height = y => y + pelvisLift;
    if (bone.name === 'spine') height = y => y + pelvisLift + (y - 25) * .245;
    if (bone.name.startsWith('thigh_')) {
        height = y => y + kneeLift + (y - kneeHeight) * (pelvisLift - kneeLift) / (hipHeight - kneeHeight);
    } else if (bone.name.startsWith('hock_')) {
        height = y => y + (y - ankleHeight) * kneeLift / (kneeHeight - ankleHeight);
    }
    const headReach = ['head','jaw'].includes(bone.name) ? -1.8 : 0;
    const point = ([x,y,z]) => [x,Number(height(y).toFixed(3)),z + headReach];
    const cubes = bone.cubes.map(cube => ({
        ...cube,
        origin: point(cube.origin),
        size: [cube.size[0],Number((height(cube.origin[1] + cube.size[1]) - height(cube.origin[1])).toFixed(3)),cube.size[2]],
        ...(cube.pivot && {pivot: point(cube.pivot)})
    }));
    return {...bone,pivot:point(bone.pivot),cubes};
}

const standing = new Map([...bones.values()].map(bone => [bone.name, standingRig(bone)]));
function segment(name, start, end, width, depth, extra, material, scar=false) {
    const [dx,dy,dz]=start.map((n,i)=>n-end[i]);
    const length=Math.hypot(dx,dy,dz);
    const pivot=start.map((n,i)=>(n+end[i])/2);
    const rotation=[Math.atan2(-dz,Math.hypot(dx,dy))*180/Math.PI,0,Math.atan2(dx,dy)*180/Math.PI];
    // Center the load-bearing volume on its joint axis, with overlap past both pivots.
    const node=bones.get(name);
    const before=node.cubes.length;
    cube(name,[pivot[0]-width/2,pivot[1]-length/2-extra,pivot[2]-depth/2],
        [width,length+2*extra,depth],material,{rotation,pivot,scar});
    standing.get(name).cubes.push(node.cubes[before]);
}
const joint = name => standing.get(name).pivot;
const link = (parent,child,width,depth,overlap,material,scar=false) =>
    segment(parent,joint(parent),joint(child),width,depth,overlap,material,scar);
for (const side of ['l','r']) {
    link('shoulder_'+side,'elbow_'+side,6.8,7.1,2.4,'fur',true);
    link('elbow_'+side,'hand_'+side,5.9,6.25,2.25,'flank',side==='r');
    link('thigh_'+side,'hock_'+side,6.4,7.3,2.5,'fur',side==='l');
    link('hock_'+side,'paw_'+side,4.95,5.55,2.35,'flank',true);
}
link('tail','tail_tip',4.35,4.9,2.1,'mane');
segment('tail_tip',joint('tail_tip'),[0,14.4,16],3.05,3.3,1.5,'fur');

json('geo/werewolf.geo.json',{'format_version':'1.12.0','minecraft:geometry':[{
    description:{identifier:'geometry.werewolf',texture_width:atlasSize,texture_height:atlasSize,
        visible_bounds_width:7,visible_bounds_height:5.5,visible_bounds_offset:[0,1.9,0]},
    bones:[...standing.values()]
}]});
png('textures/entity/werewolf.png',colors);
png('textures/entity/werewolf_glowmask.png',glow);
png('textures/block/werewolf_head.png',colors);
const trophyTextures={atlas:'witchersbestiary:block/werewolf_head',particle:'witchersbestiary:block/werewolf_head'};
for (const wall of [false,true]) {
    const map=([x,y,z])=>[8+x*.57,(wall?4.6:0)+(y-35)*.57,(wall?18.8:15)+z*.59]
        .map(n=>Number(n.toFixed(3)));
    const elements=headShapes.map(({origin,size,uv,rotation,pivot})=>{
        const faces=Object.fromEntries(Object.entries(uv).map(([face,{uv:[u,v],uv_size:[w,h]}])=>
            [face,{uv:[u,v,u+w,v+h].map(n=>n*16/atlasSize),texture:'#atlas'}]));
        let element={from:map(origin),to:map(origin.map((n,i)=>n+size[i])),faces};
        if(rotation){
            const axis=rotation[2]!==0?2:0;
            const angle=Math.sign(rotation[axis])*22.5;
            element.rotation={origin:map(pivot),axis:['x','y','z'][axis],angle};
        }
        return element;
    });
    json('models/block/werewolf_head'+(wall?'_wall':'')+'.json',{textures:trophyTextures,elements});
}

