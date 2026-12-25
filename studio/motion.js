'use strict';
// Estimate a local translation using a manually selected, textured patch.
function trackPoint(a,b,cx,cy){
 const {width:w,height:h}=a;
 if(w!==b.width||h!==b.height)return null;
 const radius=Math.max(3,Math.min(10,Math.min(w,h)/10|0));
 const x0=clamp(Math.round(cx*w),radius,w-radius-1),y0=clamp(Math.round(cy*h),radius,h-radius-1);
 if(w<=radius*2+1||h<=radius*2+1)return null;
 let best=1e9,pick=null,n=0,mean=0,square=0;
 for(let v=-radius;v<=radius;v+=2)for(let u=-radius;u<=radius;u+=2){
  const L=luma(a.data,4*((y0+v)*w+x0+u));n++;mean+=L;square+=L*L;
 }
 if(square/n-(mean/n)**2<40)return null;
 for(let y=Math.max(radius,y0-10);y<=Math.min(h-radius-1,y0+10);y++)
 for(let x=Math.max(radius,x0-10);x<=Math.min(w-radius-1,x0+10);x++){
  let cost=0;
  for(let v=-radius;v<=radius;v+=2)for(let u=-radius;u<=radius;u+=2)
   cost+=Math.abs(luma(a.data,4*((y0+v)*w+x0+u))-luma(b.data,4*((y+v)*w+x+u)));
  cost=cost/n+.14*(Math.abs(x-x0)+Math.abs(y-y0));
  if(cost<best){best=cost;pick={x:x/w,y:y/h}}
 }
 return best>29?null:pick;
}
let trackingFrame=null,stabilityFrame=null,sx=0,sy=0,follow=null;
function clearMotion(){trackingFrame=null;stabilityFrame=null;sx=sy=0;follow=null}
function compensate(c){
 if(!$('track').checked&&!$('stabilize').checked)return;
 const f=frame(raster(c,144));
 if($('stabilize').checked){
  if(stabilityFrame&&f.width===stabilityFrame.width&&f.height===stabilityFrame.height){
   const d=alignFrames(stabilityFrame,f);
   if(d.best<24){
    sx=clamp(.86*sx+d.dx/f.width,-.055,.055);
    sy=clamp(.86*sy+d.dy/f.height,-.055,.055);
   }else sx=sy=0;
  }
  stabilityFrame=f;
  let g=ctx(c);const w=c.width,h=c.height;
  g.drawImage(c,w*(.06+sx),h*(.06+sy),w*.88,h*.88,0,0,w,h);
 }
 if($('track').checked){
  const now=$('stabilize').checked?frame(raster(c,144)):f;
  if(trackingFrame){
   const pos=trackPoint(trackingFrame,now,settings.cx,settings.cy);
   if(pos){settings.cx=pos.x;settings.cy=pos.y;follow=pos}
   else{follow=null;$('track').checked=false;say('Tracking lost · Tap a textured area and re-enable')}
  }
  trackingFrame=now;
 }
}
async function bracket(track,mode){
 if(!track||!['Fusion','Focus'].includes(mode))return null;
 const key=mode==='Fusion'?'exposureCompensation':'focusDistance';
 const caps=track.getCapabilities?.(),cur=track.getSettings();
 const spec=caps?.[key];
 if(!spec||spec.max<=spec.min||typeof cur[key]!=='number'||(mode==='Focus'&&!caps.focusMode?.includes('manual')))return null;
 const start=mode==='Fusion'?Math.max(spec.min,-2):spec.min;
 const end=mode==='Fusion'?Math.min(spec.max,2):spec.max;
 const step=spec.step||((end-start)/100);
 const restore={[key]:cur[key]};
 if(mode==='Focus')restore.focusMode=cur.focusMode||'continuous';
 return {
  async set(i){
   const value=clamp(spec.min+Math.round((start+(end-start)*i/4-spec.min)/step)*step,spec.min,spec.max);
   const next={[key]:value};if(mode==='Focus')next.focusMode='manual';
   await track.applyConstraints({advanced:[next]});await wait(320);
   const seen=track.getSettings()[key];
   if(!Number.isFinite(seen)||Math.abs(seen-value)>Math.max(.01,step*.6))throw Error('Camera did not apply the bracket. Import a sequence instead.');
  },
  restore:async()=>{if(track.readyState==='live')await track.applyConstraints({advanced:[restore]})}
 };
}
async function timelapse(){
 if(busy||recording||moving())throw Error('Stop the camera or clip before assembling the strip');
 if(strip.length<2)throw Error('Capture an interval or import a sequence first');
 if(!window.MediaRecorder||!picture.captureStream)throw Error('Video encoding unavailable');
 const seq=strip.slice(),edge=+$('videoSize').value;
 const first=compose(seq[0],edge);
 const c=canvas(Math.max(2,first.width&~1),Math.max(2,first.height&~1));
 const tracks=c.captureStream(12),parts=[];
 const recorder=new MediaRecorder(tracks);
 busy=true;
 try{
  const done=new Promise((resolve,reject)=>{
   recorder.ondataavailable=e=>{if(e.data.size)parts.push(e.data)};
   recorder.onstop=resolve;recorder.onerror=()=>reject(Error('Cannot create clip'));
  });
  recorder.start();
  for(let j=0;j<seq.length;j++){
   say('Assembling '+(j+1)+' / '+seq.length);
   const f=compose(seq[j],edge),g=ctx(c);
   const z=Math.min(c.width/f.width,c.height/f.height);
   g.fillStyle='black';g.fillRect(0,0,c.width,c.height);
   g.drawImage(f,(c.width-f.width*z)/2,(c.height-f.height*z)/2,f.width*z,f.height*z);
   await wait(190);
  }
  recorder.stop();await done;
  await deliver(new Blob(parts,{type:recorder.mimeType}),fileName(recorder.mimeType.includes('mp4')?'mp4':'webm'));
 }finally{if(recorder.state==='recording')recorder.stop();tracks.getTracks().forEach(t=>t.stop());busy=false}
}
function initMotion(){
 $('track').onchange=clearMotion;$('stabilize').onchange=clearMotion;
 on('assemble',timelapse);
 on('dual',async()=>{
  if(recording||busy)throw Error('Finish capture first');
  const c=raster(source(),4096),a=await encodeImage(c),b=await encodeImage(compose(c,4096));
  await deliver(await zip([['source.'+a.type.split('/')[1],a],['grade.'+b.type.split('/')[1],b]]),fileName('zip'));
 });
}