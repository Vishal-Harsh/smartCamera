const fs=require('node:fs'),assert=require('node:assert/strict');
const code=['engine','enhance','stack','fusion','local'].map(x=>fs.readFileSync('studio/'+x+'.js','utf8')).join('\n');
const {learnDetail,developDng,calibrateFrame,applyLayers,rampRate,fuse,processFrame,defaults}=new Function(code+';return {learnDetail,developDng,calibrateFrame,applyLayers,rampRate,fuse,processFrame,defaults}')();
function sample(width,height,fn){
 const data=new Uint8ClampedArray(width*height*4);
 for(let i=0;i<width*height;i++){
  const v=fn(i%width,i/width|0);data.set([v,v,v,255],i*4);
 }
 return {width,height,data};
}
const flat=sample(97,73,()=>128);
let seed=37;
const noisy=sample(97,73,()=>128+((seed=Math.imul(seed,1664525)+1013904223>>>0)/4294967296-.5)*44);
const mse=f=>f.data.reduce((s,v,i)=>s+(i%4===0?(v-128)**2:0),0)/(f.width*f.height);
const reduced=learnDetail(noisy,false);
assert(mse(reduced)<mse(noisy)*.65);
console.log('Synthetic flat-field MSE',mse(noisy).toFixed(2),'to',mse(reduced).toFixed(2));
const doubled=learnDetail(flat,true);
assert.equal(doubled.width,194);assert.equal(mse(doubled),0);
assert.equal(calibrateFrame(flat,sample(97,73,()=>7),true).data[0],121);
assert.deepEqual(calibrateFrame(flat,flat,false),flat);
assert.throws(()=>calibrateFrame(flat,flat,true));
const spot=sample(97,73,(x,y)=>Math.hypot(x-48,y-36)<3?240:128);
assert.equal(applyLayers(spot,[['Heal',.5,.5,.08,0]]).data[(36*97+48)*4],128);
const raised=applyLayers(structuredClone(flat),[['Radial',.5,.5,.2,100]]);
assert.equal(raised.data[0],128);assert.equal(raised.data[(36*97+48)*4],255);
assert.equal(rampRate('slow',.5,1),.25);assert.equal(rampRate('fast',.5,1),3);
const pattern=sample(123,95,(x,y)=>66+(x*71+y*23)%121);
assert.deepEqual(fuse([pattern,structuredClone(pattern)],'Fusion').data,pattern.data);
const shifted=processFrame(pattern,{...defaults,'Red fringe':100});
assert.notDeepEqual(shifted.data,pattern.data);
for(let i=1;i<shifted.data.length;i+=4)assert.equal(shifted.data[i],pattern.data[i]);
function dng(le){
 const buffer=new ArrayBuffer(288),d=new DataView(buffer);
 const put=(p,x)=>d.setUint16(p,x,le),long=(p,x)=>d.setUint32(p,x,le);
 put(0,le?0x4949:0x4d4d);put(2,42);long(4,8);
 const fields=[[256,4],[257,4],[258,16],[259,1],[262,32803],[273,256],[277,1],[278,4],[279,32],[33422,0],[50717,4095]];
 put(8,fields.length);
 fields.forEach(([key,v],i)=>{
  const pos=10+12*i;put(pos,key);put(pos+2,key===33422?1:4);long(pos+4,key===33422?4:1);
  if(key===33422)new Uint8Array(buffer,pos+8,4).set([0,1,1,2]);else long(pos+8,v);
 });
 for(let i=0;i<16;i++)put(256+2*i,i%2?0:(i%8<4?4095:0));
 return buffer;
}
for(const le of [true,false]){
 const raw=dng(le),f=developDng(raw);assert.equal(f.width,2);
 assert.deepEqual([...f.data.slice(0,4)],[255,0,0,255]);
 assert.throws(()=>developDng(raw.slice(0,284)));
 new DataView(raw).setUint32(10+3*12+8,7,le);assert.throws(()=>developDng(raw));
}
console.log('DNG bounds, optics, fusion, calibration, adjustment layers, neural processing and speed ramps passed');
