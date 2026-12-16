// Original mono foley and vocal synthesis. Run with an FFmpeg executable as the only argument.
import fs from 'node:fs';
import {spawnSync} from 'node:child_process';
import {fileURLToPath} from 'node:url';

const ffmpeg=process.argv[2]??'ffmpeg';
const sounds=new URL('../src/main/resources/assets/witchersbestiary/sounds/werewolf/',import.meta.url);
const rate=32000;
fs.mkdirSync(sounds,{recursive:true});
const TAU=Math.PI*2;
const clips={
    breath:{duration:1.55,kind:'breath',volume:.23},
    sniff:{duration:.77,kind:'sniff',volume:.22},
    growl:{duration:1.07,kind:'growl',pitch:65,volume:.45},
    howl:{duration:1.78,kind:'howl',pitch:232,volume:.60},
    rage:{duration:1.95,kind:'howl',pitch:183,volume:.68},
    hurt:{duration:.54,kind:'hurt',pitch:103,volume:.42},
    death:{duration:1.43,kind:'death',pitch:83,volume:.50},
    claw:{duration:.32,kind:'claw',volume:.46},
    leap:{duration:.48,kind:'leap',volume:.40},
    land:{duration:.41,kind:'land',volume:.43},
    foot:{duration:.23,kind:'foot',volume:.26},
    gallop:{duration:.24,kind:'land',volume:.28}
};
function interpolate(points,t) {
    for(let i=1;i<points.length;i++){
        const [b,v]=points[i], [a,u]=points[i-1];
        if(t<=b){
            const r=(t-a)/(b-a);
            return u+(v-u)*r*r*(3-2*r);
        }
    }
    return points.at(-1)[1];
}
function band(frequency,q) {
    const w=TAU*frequency/rate, a=Math.sin(w)/(2*q),
        factor=1/(1+a), b=a*factor, k=2*Math.cos(w)*factor, l=(a-1)*factor;
    let x1=0,x2=0,y1=0,y2=0;
    return x=>{
        const y=b*(x-x2)+k*y1+l*y2;
        x2=x1;x1=x;y2=y1;y1=y;
        return y;
    };
}
function pulse(t,center,width){
    return Math.exp(-((t-center)**2)/(width*width));
}
function generate({kind,duration,pitch,volume},seed){
    const sampleCount=Math.ceil(duration*rate);
    const data=new Float32Array(sampleCount);
    const chest=band(215,.8), mouth=band(550,3), nose=band(1120,3.8), throat=band(324,2.7), air=band(1840,.65);
    const ground=band(115,1.3), grit=band(760,.85);
    let phase=0, undertone=0, peak=.01, ambientNoise=0;
    for(let i=0;i<sampleCount;i++){
        seed^=seed<<13;seed^=seed>>>17;seed^=seed<<5;
        const noise=(seed>>>0)/2147483648-1;
        ambientNoise+=.08*(noise-ambientNoise);
        const t=i/rate, p=t/duration;
        const breath=air(noise)+.45*grit(noise);
        let y;
        if(kind==='howl'||kind==='growl'||kind==='hurt'||kind==='death'){
            const curve=kind==='howl'?
                [[0,.66],[.12,.8],[.34,1.09],[.51,1.05],[.72,.99],[.87,.85],[1,.65]]:
                [[0,.78],[.16,1.18],[.43,.93],[.68,.74],[1,.5]];
            const f=pitch*interpolate(curve,p)*(1+ambientNoise*.09+Math.sin(TAU*(4.7*t+.12*Math.sin(10*t)))*.025);
            phase+=TAU*f/rate;
            undertone+=TAU*(f*.51+Math.sin(TAU*2*t)*1.5)/rate;
            const glottal=Math.tanh(2.3*(Math.sin(phase)+.27*Math.sin(2*phase-.6)+.19*Math.sin(3*phase-.2)));
            const rough=(.68+.21*Math.sin(TAU*29*t)+.07*Math.sin(TAU*47*t))*Math.sin(undertone);
            const voice=glottal+.31*rough+.35*noise+.15*ambientNoise;
            const ring=(kind==='howl'?.24:.10)*nose(voice)+.49*mouth(voice)+.42*throat(voice);
            const rasp=chest(voice)*.42+breath*(kind==='howl'?.105:.38)+rough*(kind==='howl'?.12:.35);
            const envelope=kind==='howl'?
                interpolate([[0,0],[.1,.36],[.24,.92],[.45,1],[.67,.82],[.8,.66],[.93,.19],[1,0]],p):
                interpolate([[0,0],[.05,.5],[.21,1],[.45,.64],[.76,.29],[1,0]],p);
            y=(ring+rasp)*envelope*(1+.08*Math.sin(TAU*5.7*t));
            if(kind==='howl' && i>rate*.065) y+=data[i-Math.floor(rate*.065)]*.12;
        } else if (kind==='sniff'||kind==='breath'){
            const envelope=kind==='sniff' ? pulse(p,.2,.11)+.83*pulse(p,.55,.09)+.30*pulse(p,.77,.13)
                : .78*pulse(p,.25,.16)+pulse(p,.68,.20);
            y=(breath+.66*chest(noise)+.49*throat(noise))*envelope;
        } else if (kind==='claw'){
            y=(breath*.91+grit(noise)*.7)*pulse(p,.36,.19)+.6*ground(noise)*pulse(p,.48,.13);
        } else {
            const impact=pulse(p,kind==='leap'?.31:.12,.11);
            y=(ground(noise)+.48*chest(noise))*impact+
                (.28*grit(noise)+.14*breath)*(pulse(p,.25,.14)+.46*pulse(p,.52,.13));
        }
        y*=Math.min(1,p*100,(1-p)*40);
        data[i]=y;
        peak=Math.max(peak,Math.abs(y));
    }
    const pcm=Buffer.alloc(data.length*2);
    for(let i=0;i<data.length;i++) pcm.writeInt16LE(Math.round(data[i]/peak*volume*32767),i*2);
    return pcm;
}
for(const [i,[name,clip]] of Object.entries(clips).entries()){
    const output=fileURLToPath(new URL(name+'.ogg',sounds));
    const result=spawnSync(ffmpeg,['-hide_banner','-loglevel','error','-y','-f','s16le','-ac','1','-ar',String(rate),
        '-i','pipe:0','-c:a','libvorbis','-q:a','5',output],{input:generate(clip,0x42ae32+i*22539)});
    if (result.status!==0) throw new Error(result.error??result.stderr.toString());
}

