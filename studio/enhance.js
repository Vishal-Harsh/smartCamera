'use strict';
function rampRate(mode,t,base){
 const middle=Math.sin(Math.PI*clamp(t,0,1))**2;
 return clamp(base*(mode==='slow'?1-.75*middle:mode==='fast'?1+2*middle:mode==='rise'?.5+1.5*t:1),.25,4);
}
// Per-photo residual network. Blind-spot regression excludes the noisy centre.
// For 2x, supervise four subpixels using the original and its own area reduction.
function learnDetail(f,up){
 const {width:w,height:h,data:p}=f;
 if(Math.min(w,h)<16)throw Error('Choose a larger still');
 const plane=new Float32Array(w*h);
 for(let i=0;i<plane.length;i++)plane[i]=luma(p,4*i);
 const W=w>>1,H=h>>1,half=new Float32Array(W*H);
 if(up)for(let y=0;y<H;y++)for(let x=0;x<W;x++){
  const i=2*y*w+2*x;half[y*W+x]=(plane[i]+plane[i+1]+plane[i+w]+plane[i+w+1])*.25;
 }
 let seed=601;
 const random=()=>((seed=Math.imul(seed,1664525)+1013904223>>>0)/4294967296);
 const count=up?4:1;
 const input=new Float32Array(9),hidden=new Float32Array(12),prediction=new Float32Array(count);
 const a=Float32Array.from({length:108},()=>.5*(random()-.5)),b=new Float32Array(12*count);
 function infer(src,i,stride){
  let n=0,sum=0;
  for(let v=-1;v<=1;v++)for(let u=-1;u<=1;u++)if(v||u){
   const val=src[i+v*stride+u];sum+=val;input[n++]=val;
  }
  const mean=up?src[i]:sum/8;
  for(let k=0;k<8;k++)input[k]=(input[k]-mean)/128;
  input[8]=1;
  prediction.fill(0);
  for(let j=0;j<12;j++){
   let z=0;for(let k=0;k<9;k++)z+=a[j*9+k]*input[k];
   hidden[j]=Math.max(0,z);
   for(let k=0;k<count;k++)prediction[k]+=hidden[j]*b[j*count+k];
  }
  return mean;
 }
 const stride=up?W:w,rows=up?H:h;
 for(let t=0;t<16000;t++){
  const x=1+Math.floor(random()*(stride-2)),y=1+Math.floor(random()*(rows-2)),idx=y*stride+x;
  const mean=infer(up?half:plane,idx,stride),rate=.035*(1-.92*t/16000);
  for(let k=0;k<count;k++){
   const target=plane[up?(2*y+(k>>1))*w+2*x+(k&1):idx];
   prediction[k]=rate*clamp((target-mean)/128-prediction[k],-.4,.4);
  }
  for(let j=0;j<12;j++)if(hidden[j]){
   let grad=0;
   for(let k=0;k<count;k++){
    grad+=prediction[k]*b[j*count+k];b[j*count+k]+=prediction[k]*hidden[j];
   }
   for(let k=0;k<9;k++)a[j*9+k]+=grad*input[k];
  }
 }
 const width=up?2*w:w,height=up?2*h:h,data=new Uint8ClampedArray(width*height*4);
 for(let y=0;y<h;y++)for(let x=0;x<w;x++){
  const i=y*w+x,edge=!x||!y||x===w-1||y===h-1;
  const mean=edge?plane[i]:infer(plane,i,w);
  for(let k=0;k<count;k++){
   const j=4*(up?(2*y+(k>>1))*width+2*x+(k&1):i);
   let delta=edge?0:mean+128*prediction[k]-plane[i];
   delta=up?clamp(delta,-30,30):delta*.8/(1+(delta/32)**2);
   for(let c=0;c<3;c++)data[j+c]=p[i*4+c]+delta;
   data[j+3]=p[i*4+3];
  }
 }
 return {width,height,data};
}
function calibrateFrame(f,ref,dark){
 if(f.width!==ref.width||f.height!==ref.height)throw Error('Use matching dimensions');
 const avg=analyze(ref).avg;
 if(dark?avg>48:avg<45||avg>245)throw Error('Check the calibration exposure');
 const map=dark?ref.data:blurFrame(ref,Math.max(2,Math.round(f.width/60)));
 const out=f.data.slice();
 for(let i=0;i<out.length;i+=4){
  const factor=dark?1:clamp(avg/Math.max(1,luma(map,i)),.5,2.5);
  for(let k=i;k<i+3;k++)out[k]=dark?out[k]-map[k]:out[k]*factor;
 }
 return {...f,data:out};
}
// TIFF/DNG subset. Validate all strip lengths before allocating pixel buffers.
function developDng(buffer){
 const d=new DataView(buffer),le=d.getUint16(0)===0x4949;
 if((!le&&d.getUint16(0)!==0x4d4d)||d.getUint16(2,le)!==42)throw Error('Invalid TIFF header');
 const u16=i=>d.getUint16(i,le),u32=i=>d.getUint32(i,le);
 const dirs=[u32(4)],seen=new Set();
 while(dirs.length&&seen.size<12){
  const pos=dirs.shift();if(!pos||seen.has(pos))continue;
  seen.add(pos);
  const n=u16(pos),tags=new Map();
  if(n>2048)throw Error('Too many DNG fields');
  for(let i=0;i<n;i++){
   const e=pos+2+i*12,type=u16(e+2),size=({1:1,3:2,4:4,5:8,13:4})[type],count=u32(e+4);
   if(!size||!count||count>16384)continue;
   const start=count*size<=4?e+8:u32(e+8);
   tags.set(u16(e),()=>Array.from({length:count},(_,k)=>{
    const a=start+size*k;
    return size===1?d.getUint8(a):size===2?u16(a):size===4?u32(a):u32(a)/Math.max(1,u32(a+4));
   }));
  }
  const get=(id,fallback=[])=>tags.has(id)?tags.get(id)():fallback;
  const scalar=(id,v=0)=>get(id)[0]??v;
  dirs.push(...get(330).slice(0,10),u32(pos+2+n*12));
  if(scalar(262)!==32803)continue;
  if(scalar(259,1)!==1||scalar(258)!==16||scalar(277,1)!==1)throw Error('Requires uncompressed 16-bit Bayer DNG');
  const w=scalar(256),h=scalar(257),pat=get(33422),rows=scalar(278,h),starts=get(273),lengths=get(279);
  if(w<2||h<2||w*h>64000000||!rows||starts.length!==Math.ceil(h/rows)||lengths.length!==starts.length||
     pat.slice().sort().join('')!=='0112'||get(33421,[2,2]).join()!=='2,2')throw Error('Unsupported DNG layout');
  for(let i=0;i<starts.length;i++){
   const size=Math.min(rows,h-i*rows)*w*2;
   if(lengths[i]!==size||starts[i]+size>buffer.byteLength)throw Error('Invalid DNG strip');
  }
  const black=get(50714,[0]),white=scalar(50717,65535),neutral=get(50728,[1,1,1]);
  const step=2*Math.max(1,Math.ceil(Math.max(w,h)/6400)),width=Math.floor(w/step),height=Math.floor(h/step);
  const data=new Uint8ClampedArray(width*height*4),rgb=new Float32Array(3);
  for(let y=0;y<height;y++)for(let x=0;x<width;x++){
   rgb.fill(0);
   for(let v=0;v<step;v++){
    const Y=y*step+v,offset=starts[Math.floor(Y/rows)]+2*((Y%rows)*w+x*step);
    for(let u=0;u<step;u++){
     const t=(v%2)*2+u%2,c=pat[t],bias=black[t%black.length];
     rgb[c]+=Math.max(0,u16(offset+2*u)-bias)/Math.max(1,white-bias);
    }
   }
   const i=4*(y*width+x);
   for(let c=0;c<3;c++){
    const value=rgb[c]*(c===1?2:4)/step/step/clamp(neutral[c]||1,.1,8);
    data[i+c]=255*(value<=.0031308?12.92*value:1.055*value**(1/2.4)-.055);
   }
   data[i+3]=255;
  }
  return {width,height,data};
 }
 throw Error('Bayer data missing');
}
// Inputs are throwaway rasters, so move buffers into one short-lived local worker.
async function imageJob(method,args){
 const jobs={learnDetail,calibrateFrame,developDng,fuse};
 if(!Object.hasOwn(jobs,method))throw Error('Unknown operation');
 if(typeof Worker==='undefined')return jobs[method](...args);
 const source=['const clamp='+clamp+';const luma='+luma+';',analyze,blurFrame,learnDetail,calibrateFrame,
  developDng,alignFrames,normalized,exposedWeight,multiscaleFusion,fuse,
  'onmessage=({data})=>{try{const f='+method+'(...data);postMessage(f,[f.data.buffer])}catch(e){postMessage({error:e.message})}}'].join('\n');
 const url=URL.createObjectURL(new Blob([source],{type:'text/javascript'}));
 let worker,timer;
 try{
  try{worker=new Worker(url)}catch{return jobs[method](...args)}
  return await new Promise((resolve,reject)=>{
   timer=setTimeout(()=>reject(Error('Image operation timed out')),90000);
   worker.onerror=()=>reject(Error('Image operation failed'));
   worker.onmessage=({data})=>data.error?reject(Error(data.error)):resolve(data);
   const buffers=args.flat().map(v=>v instanceof ArrayBuffer?v:v?.data?.buffer).filter(Boolean);
   worker.postMessage(args,[...new Set(buffers)]);
  });
 }finally{clearTimeout(timer);worker?.terminate();URL.revokeObjectURL(url)}
}
function initEnhance(){
 async function run(label,operation){
  if(moving()||busy||recording)throw Error('Stop capture first');
  busy=true;say('Processing…');
  try{
   await wait(40);
   const result=await operation();
   add(from(result));selectStill(strip.length-1);
   say(label+' · '+result.width+' × '+result.height);
  }finally{busy=false}
 }
 for(const up of [false,true])on(up?'upscale':'neural',()=>run(up?'2×':'Denoised',()=>imageJob('learnDetail',[frame(raster(still,up?960:1440)),up])));
 for(const dark of [false,true])files(dark?'darkFrame':'flatFrame',([file])=>run('Calibrated',async()=>{
  const f=frame(raster(still,2048)),ref=frame(await decode(file,2048));
  return imageJob('calibrateFrame',[f,ref,dark]);
 }));
 files('rawFile',([file])=>run('Developed',async()=>{
  if(file.size>140000000)throw Error('DNG exceeds 140 MB');
  return imageJob('developDng',[await file.arrayBuffer()]);
 }));
}
