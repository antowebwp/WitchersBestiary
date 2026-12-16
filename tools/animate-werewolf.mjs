// Original GeckoLib key poses. Times are server ticks at 20 TPS.
import fs from 'node:fs';

const output=new URL('../src/main/resources/assets/witchersbestiary/animations/werewolf.animation.json',import.meta.url);
const clips={};
const rig=['root','hips','spine','chest','dorsal_mane','neck','head','jaw','tail','tail_tip',
    ...['l','r'].flatMap(s=>['shoulder','elbow','hand','thigh','hock','paw'].map(n=>n+'_'+s))];
const zero=[0,0,0], one=[1,1,1];
const add=(a,b)=>a.map((x,i)=>x+b[i]);
const neutral={spine:[6,0,0],chest:[3,0,0],neck:[-6,0,0],jaw:[9,0,0],
    shoulder_l:[-10,0,6],shoulder_r:[-10,0,-6],elbow_l:[-14,0,0],elbow_r:[-14,0,0]};
function clip(name,length,frames,loop=false) {
    const bones={};
    for(const name of rig) {
        const channels={rotation:{},position:{},scale:{}};
        for(const [tick,extra,position={},scale={}] of frames) {
            const time=String(tick/20);
            channels.rotation[time]=add(neutral[name]??zero,extra[name]??zero);
            channels.position[time]=position[name]??zero;
            channels.scale[time]=scale[name]??one;
        }
        bones[name]=Object.fromEntries(Object.entries(channels).map(([key,track])=>{
            const values=Object.values(track);
            return [key,values.every(value=>value.every((n,i)=>n===values[0][i]))?values[0]:track];
        }));
    }
    clips['animation.werewolf.'+name]={loop,animation_length:length/20,bones};
}

clip('idle',100,[
    [0,{}],[18,{head:[4,10,-2],tail:[0,5,0]},{chest:[0,.4,0]},{chest:[1.025,1.014,1.035]}],
    [34,{head:[-3,14,1],neck:[-4,2,0],jaw:[4,0,0]}],[49,{head:[-5,3,1],jaw:[-4,0,0]},{chest:[0,.5,0]}],
    [55,{head:[-7,3,1],jaw:[-5,0,0]}],[60,{head:[-4,-1,0],jaw:[-2,0,0]}],
    [75,{head:[3,-9,-1],tail:[0,-6,0]},{chest:[0,.3,0]},{chest:[1.02,1.012,1.03]}],
    [100,{}]
],true);

function stride(t, period, stalking=false) {
    const phase=t/period*Math.PI*2, wave=Math.sin(phase);
    const reach=stalking?11:21;
    const rotations={spine:[stalking?14:4,4*wave,0],hips:[0,6*wave,3*wave],
        head:[stalking?-11:-1,-5*wave,-2*wave],jaw:[stalking?-3:2,0,0],tail:[0,-12*wave,3*wave]};
    const offsets={hips:[0,(stalking?-1.4:0)+Math.abs(wave)*.42,0]};
    for(const [side,sign] of [['l',-1],['r',1]]) {
        let swing=sign*wave, lift=Math.max(0,sign*Math.cos(phase));
        rotations['thigh_'+side]=[swing*reach-8*lift,0,0];
        rotations['hock_'+side]=[lift*24,0,0];
        rotations['paw_'+side]=[-swing*reach-14*lift,0,0];
        rotations['shoulder_'+side]=[-swing*reach*.58,0,0];
        rotations['elbow_'+side]=[7+swing*10,0,0];
    }
    return [t,rotations,offsets];
}
for (const [name,period] of [['walk',32],['stalk',44]]){
    clip(name,period,Array.from({length:9},(_,i)=>stride(i*period/8,period,name==='stalk')),true);
}

const geometry = JSON.parse(fs.readFileSync(new URL('../src/main/resources/assets/witchersbestiary/geo/werewolf.geo.json',import.meta.url)))['minecraft:geometry'][0];
const bonesByName = new Map(geometry.bones.map(bone => [bone.name, bone]));
const radians = angle => angle * Math.PI / 180;
const degrees = angle => angle * 180 / Math.PI;
const signedAngle = angle => ((angle + 180) % 360 + 360) % 360 - 180;
const profile = ([,y,z]) => [y,z];
const delta = (a,b) => a.map((n,i) => n-b[i]);

function pitch([y,z], angle) {
    const cos = Math.cos(radians(angle)), sin = Math.sin(radians(angle));
    return [y*cos+z*sin,z*cos-y*sin];
}

function rotatePoint(point, [x,y,z]) {
    const [sinX,sinY,sinZ]=[-x,y,-z].map(angle=>Math.sin(radians(angle)));
    const [cosX,cosY,cosZ]=[-x,y,-z].map(angle=>Math.cos(radians(angle)));
    let [a,b,c]=point;
    [b,c]=[b*cosX-c*sinX,c*cosX+b*sinX];
    [a,c]=[a*cosY+c*sinY,c*cosY-a*sinY];
    return [a*cosZ-b*sinZ,b*cosZ+a*sinZ,c];
}

function sampleTrack(phase, keys) {
    const index = keys.findIndex(([time]) => phase <= time);
    if (index <= 0) return keys[index === 0 ? 0 : keys.length-1].slice(1);
    const [start,...from] = keys[index-1], [end,...to] = keys[index];
    const p = (phase-start)/(end-start);
    return from.map((value,i) => value+(to[i]-value)*p);
}

const forePath = [[0,-17,0],[.27,8,0],[.36,13,3],[.54,8,8],[.74,-17,7],[1,-17,0]];
const hindPath = [[0,-13,0],[.28,12,0],[.38,18,4],[.57,10,11],[.80,-12,9],[1,-13,0]];

function lope(t, period, strength=1, standing=false) {
    const phase=t/period;
    const wave=Math.cos(phase*Math.PI*2+.55);
    const extension=standing ? 0 : (1+wave)/2;
    const airborne=standing ? 0 : Math.max(0,Math.sin((phase-.31)*Math.PI*4))*.85;
    const rotations={
        hips:[-6+11*extension,0,0],
        spine:[62+10*extension,0,0],
        chest:[9-16*extension,0,0],
        neck:[-24+4*extension,0,0],
        head:[-44-5*extension,0,0],
        jaw:[5+7*extension,0,0],
        tail:[38+14*extension,0,0],
        tail_tip:[8*wave,0,0],
        dorsal_mane:[9*extension,0,0]
    };
    const offsets={
        hips:[0,-.8+1.1*extension+airborne,0],
        chest:[0,1.0+6.6*extension,0],
        neck:[0,1.1+2.7*extension,-1.7],
        head:[0,.8,-1.4*extension]
    };
    const pitchOf=name => (rotations[name]?.[0]??0)+(neutral[name]?.[0]??0);
    function globalPivot(name) {
        let point = profile(bonesByName.get(name).pivot);
        for(let bone=bonesByName.get(name);bone;bone=bonesByName.get(bone.parent)){
            const pivot=profile(bone.pivot);
            point=add(add(pitch(delta(point,pivot),pitchOf(bone.name)),pivot),profile(offsets[bone.name]??zero));
        }
        return point;
    }
    function placeLimb(side, fore, lag) {
        const [upper,lower,tip]=(fore?['shoulder','elbow','hand']:['thigh','hock','paw']).map(name=>name+'_'+side);
        const limbPhase=(phase+1-lag)%1;
        const [reach,lift]=standing ? [fore?-2:1,0] : sampleTrack(limbPhase,fore?forePath:hindPath);
        const [y,z]=globalPivot(upper);
        const parentPitch=fore ? pitchOf('hips')+pitchOf('spine')+pitchOf('chest') : pitchOf('hips');
        const axis=name=>profile(bonesByName.get(name).pivot);
        const upperVector=delta(axis(lower),axis(upper)), lowerVector=delta(axis(tip),axis(lower));
        const firstLength=Math.hypot(...upperVector), secondLength=Math.hypot(...lowerVector);
        const tipPitch=fore ? -49 + 19*lift/12 : -24*lift/12;
        let tipBottom=Infinity;
        for(const cube of bonesByName.get(tip).cubes){
            for(const dy of [0,cube.size[1]]) for(const dz of [0,cube.size[2]]){
                let point=add(profile(cube.origin),[dy,dz]);
                if(cube.rotation){
                    const pivot=profile(cube.pivot);
                    point=add(pivot,pitch(delta(point,pivot),cube.rotation[0]));
                }
                tipBottom=Math.min(tipBottom,pitch(delta(point,axis(tip)),tipPitch)[0]);
            }
        }
        const targetY=-tipBottom+lift*strength+.35;
        const maxReach=firstLength+secondLength-.2;
        const rise=Math.max(-maxReach,Math.min(maxReach,targetY-y));
        const maxStride=Math.sqrt(Math.max(0,maxReach**2-rise**2));
        const desiredZ=z+reach*strength;
        // Front claws and rear paws have separate tracks along the sagittal plane.
        const stride=Math.max(-maxStride,Math.min(maxStride,desiredZ-z));
        const distance=Math.max(.01,Math.hypot(rise,stride));
        const bearing=Math.atan2(stride,rise);
        const triangle=Math.acos(Math.max(-1,Math.min(1,(firstLength**2+distance**2-secondLength**2)/(2*firstLength*distance))));
        const elbowAngle=bearing+(fore?-1:1)*triangle;
        const upperY=firstLength*Math.cos(elbowAngle), upperZ=firstLength*Math.sin(elbowAngle);
        const lowerAngle=Math.atan2(stride-upperZ,rise-upperY);
        const topPitch=degrees(Math.atan2(upperVector[1],upperVector[0])-elbowAngle);
        const bottomPitch=degrees(Math.atan2(lowerVector[1],lowerVector[0])-lowerAngle);
        rotations[upper]=[signedAngle(topPitch-parentPitch)-(neutral[upper]?.[0]??0),0,-(neutral[upper]?.[2]??0)];
        rotations[lower]=[signedAngle(bottomPitch-topPitch)-(neutral[lower]?.[0]??0),0,0];
        rotations[tip]=[signedAngle(tipPitch-bottomPitch),0,0];
    }
    for (const [side,lag] of [['l',0],['r',.09]]){
        placeLimb(side,true,lag);
        placeLimb(side,false,.52+lag);
    }
    let lowest = Infinity;
    for (const bone of bonesByName.values()) {
        if (!/^(shoulder|elbow|hand|thigh|hock|paw)_/.test(bone.name)) continue;
        for (const cube of bone.cubes){
            for(const x of [0,cube.size[0]]) for(const y of [0,cube.size[1]]) for(const z of [0,cube.size[2]]){
                let point=add(cube.origin,[x,y,z]);
                if(cube.rotation) point=add(cube.pivot,rotatePoint(delta(point,cube.pivot),cube.rotation));
                for(let joint=bone;joint;joint=bonesByName.get(joint.parent)){
                    const rotation=add(neutral[joint.name]??zero,rotations[joint.name]??zero);
                    point=add(add(joint.pivot,rotatePoint(delta(point,joint.pivot),rotation)),offsets[joint.name]??zero);
                }
                lowest=Math.min(lowest,point[1]);
            }
        }
    }
    offsets.hips[1]+=Math.max(0,.27-lowest);
    return [t,rotations,offsets,{dorsal_mane:[.94,1,.61]}];
}

clip('run',16,Array.from({length:33},(_,i)=>lope(i*.5,16)),true);
clip('retreat',19,Array.from({length:39},(_,i)=>lope(i*.5,19,.78)),true);

function swipe(t,side,phase){
    const other=side==='l'?'r':'l', mirror=side==='l'?-1:1;
    if(phase==='raise') return [t,{spine:[3,20*mirror,0],chest:[-4,14*mirror,3*mirror],
        head:[-8,-20*mirror,0],jaw:[13,0,0],['shoulder_'+side]:[-52,-24*mirror,29*mirror],
        ['elbow_'+side]:[58,0,0],['shoulder_'+other]:[14,0,-7*mirror],
        ['thigh_'+other]:[-17,0,0],['hock_'+other]:[21,0,0]}, {hips:[0,-1.2,0]}];
    return [t,{spine:[18,-29*mirror,8*mirror],chest:[-5,-18*mirror,0],
        head:[-8,20*mirror,0],jaw:[16,0,0],['shoulder_'+side]:[-99,27*mirror,-18*mirror],
        ['elbow_'+side]:[2,0,0],['hand_'+side]:[17,20*mirror,0],
        ['shoulder_'+other]:[12,0,-10*mirror],['thigh_'+side]:[-19,0,0],['hock_'+side]:[23,0,0]},
        {hips:[0,-1.45,-1.1]}];
}
for(const [clipName,side] of [['left','l'],['right','r']]){
    clip(clipName,21,[[0,{}],swipe(5,side,'raise'),swipe(8,side,'hit'),swipe(10,side,'hit'),[21,{}]]);
}
clip('double',36,[[0,{}],swipe(5,'l','raise'),swipe(8,'l','hit'),swipe(11,'l','hit'),
    swipe(18,'r','raise'),swipe(21,'r','hit'),swipe(24,'r','hit'),[36,{}]]);
clip('sweep',32,[[0,{}],swipe(7,'r','raise'),
    [10,{spine:[-8,39,7],head:[-5,-30,0],jaw:[23,0,0],shoulder_r:[-75,-31,57],elbow_r:[12,0,0]}],
    [13,{spine:[17,-28,-8],chest:[-5,-31,0],head:[-7,25,0],jaw:[13,0,0],
        shoulder_r:[-75,48,-40],elbow_r:[-9,0,0],hand_r:[14,0,16],shoulder_l:[12,-10,0]}, {hips:[0,-1.4,-1]}],
    [19,{spine:[-18,-47,-8],head:[-2,25,0],shoulder_r:[-56,43,-33],elbow_r:[24,0,0]}],[32,{}]]);
clip('rend',37,[[0,{}],[7,{spine:[13,0,0],head:[-9,0,0],jaw:[23,0,0],shoulder_l:[-120,0,-20],
    shoulder_r:[-120,0,20],elbow_l:[56,0,0],elbow_r:[56,0,0]}],
    [12,{spine:[13,0,0],head:[-14,0,0],jaw:[33,0,0],shoulder_l:[-153,0,-20],
        shoulder_r:[-153,0,20],elbow_l:[60,0,0],elbow_r:[60,0,0]}],
    [16,{spine:[23,0,0],head:[14,0,0],jaw:[-5,0,0],shoulder_l:[-71,16,5],shoulder_r:[-71,-16,-5],
        elbow_l:[-12,0,0],elbow_r:[-12,0,0],hand_l:[19,0,0],hand_r:[19,0,0],
        thigh_l:[-18,0,0],thigh_r:[-18,0,0],hock_l:[29,0,0],hock_r:[29,0,0]},{hips:[0,-2,-1.5]}],
    [23,{spine:[15,0,1],shoulder_l:[-37,0,0],shoulder_r:[-37,0,0],head:[9,0,0]}],[37,{}]]);

const crouch={spine:[27,0,0],neck:[-15,0,0],head:[-8,0,0],
    thigh_l:[-35,0,4],thigh_r:[-35,0,-4],hock_l:[50,0,0],hock_r:[50,0,0],
    shoulder_l:[-27,0,-9],shoulder_r:[-27,0,9],elbow_l:[25,0,0],elbow_r:[25,0,0]};
clip('leap',38,[[0,crouch,{hips:[0,-4.8,0]}],[9,crouch,{hips:[0,-5.7,0]}],
    [12,{spine:[48,0,0],neck:[-25,0,0],head:[-13,0,0],jaw:[19,0,0],
        shoulder_l:[-119,0,-9],shoulder_r:[-116,0,9],elbow_l:[8,0,0],elbow_r:[8,0,0],
        thigh_l:[39,0,0],thigh_r:[39,0,0],hock_l:[-9,0,0],hock_r:[-9,0,0],tail:[31,0,0]}],
    [18,{spine:[50,0,0],neck:[-24,0,0],head:[-13,0,0],jaw:[19,0,0],shoulder_l:[-110,0,0],
        shoulder_r:[-110,0,0],thigh_l:[-19,0,0],thigh_r:[-25,0,0],hock_l:[44,0,0],hock_r:[44,0,0]}],
    [26,crouch,{hips:[0,-4.3,0]}],[38,crouch,{hips:[0,-4.8,0]}]]);
clip('land',12,[[0,crouch,{hips:[0,-4.8,0]}],[4,{...crouch,spine:[33,0,0],
    shoulder_l:[-31,0,0],shoulder_r:[-31,0,0]},{hips:[0,-6.3,1]}],[12,{}]]);

for(const [name,length,amplitude] of [['howl',34,1],['rage',38,1.24]]){
    clip(name,length,[[0,{}],[5,{spine:[-14,0,0],jaw:[-6,0,0],head:[14,0,0]}],
        [10,{spine:[-12,0,0],neck:[-8,0,0],head:[-32*amplitude,0,0],jaw:[36*amplitude,0,0],
            shoulder_l:[5,0,-18*amplitude],shoulder_r:[5,0,18*amplitude],tail:[-18,0,0]},
            {chest:[0,.65,0]},{chest:[1.055,1.025,1.04]}],
        [Math.round(length*.67),{spine:[-9,0,-3],head:[-36*amplitude,3,0],jaw:[30*amplitude,0,0],
            shoulder_l:[8,0,-14*amplitude],shoulder_r:[8,0,14*amplitude],tail:[-11,13,0]}],
        [length,{}]]);
}
clip('regenerate',60,[[0,crouch,{hips:[0,-3.2,0]}],
    [8,{...crouch,head:[21,-8,5],jaw:[17,0,0]}, {hips:[0,-5.7,0]}, {chest:[1.035,1.02,1.035]}],
    [18,{...crouch,head:[13,10,-4],jaw:[10,0,0]}, {hips:[0,-4.8,0]}],
    [30,{...crouch,head:[21,-6,5],jaw:[20,0,0]}, {hips:[0,-5.7,0]}, {chest:[1.035,1.02,1.035]}],
    [47,{...crouch,head:[10,3,-1],jaw:[8,0,0]}, {hips:[0,-4.8,0]}],[60,{}]]);
clip('hurt',12,[[0,{}],[3,{spine:[10,-13,11],head:[-17,-14,-5],jaw:[15,0,0],shoulder_l:[-38,0,-9]},
    {hips:[0,-.8,1]}],[12,{}]]);
clip('stun',18,[[0,crouch,{hips:[0,-2.1,0]}],[6,{...crouch,head:[27,12,-10]},{hips:[0,-2.8,0]}],
    [13,{...crouch,head:[14,-12,8]},{hips:[0,-2.4,0]}],[18,crouch,{hips:[0,-2.1,0]}]],true);
clip('death',30,[[0,{}],[7,{...crouch,head:[18,13,-8],jaw:[17,0,0]},{hips:[0,-5.7,0]}],
    [17,{root:[0,0,61],spine:[-22,0,0],jaw:[13,0,0],shoulder_r:[-44,-8,0],hock_l:[24,0,0]},
        {root:[1,-.5,0],hips:[0,-4.8,0]}],
    [30,{root:[0,0,88],spine:[-24,0,0],head:[8,3,10],jaw:[12,0,0],shoulder_r:[-55,-14,0],hock_l:[27,0,0]},
        {root:[2,3.4,0]}]]);
if (process.argv[2]) {
    const [tick, rotations, position, scale] = lope(0, 16, 1, true);
    clip('quadruped_preview',1,[[tick,rotations,position,scale]]);
    fs.writeFileSync(process.argv[2],JSON.stringify({animations:clips}));
    delete clips['animation.werewolf.quadruped_preview'];
}
fs.writeFileSync(output,JSON.stringify({format_version:'1.8.0',animations:clips})+'\n');

