'use strict';
// Soft clone stamps expressed in normalized image coordinates. No source file is modified.
function stamp(f,points){
 const {data:p,width:w,height:h}=f;
 for(const [sx,sy,tx,ty,radius] of points){
  const r=Math.max(1,Math.round(radius*Math.min(w,h))),x=Math.round(tx*w),y=Math.round(ty*h);
  const dx=Math.round(sx*w)-x,dy=Math.round(sy*h)-y;
  const saved=new Uint8ClampedArray(4*(2*r+1)**2);
  for(let v=-r;v<=r;v++)for(let u=-r;u<=r;u++){
   let a=4*(clamp(x+u+dx,0,w-1)+w*clamp(y+v+dy,0,h-1)),b=4*((v+r)*(2*r+1)+u+r);
   for(let k=0;k<3;k++)saved[b+k]=p[a+k];
  }
  for(let v=-r;v<=r;v++)for(let u=-r;u<=r;u++){
   if(x+u<0||x+u>=w||y+v<0||y+v>=h)continue;
   const t=clamp((1-Math.sqrt(u*u+v*v)/r)*3,0,1);
   let a=4*(x+u+w*(y+v)),b=4*((v+r)*(2*r+1)+u+r);
   for(let k=0;k<3;k++)p[a+k]+=(saved[b+k]-p[a+k])*t;
  }
 }
}
let cloneFrom=null;
function localPoint(x,y){
 if(layerPoint(x,y))return true;
 if(!$('clone').checked)return false;
 if(moving()){say('Choose a still for retouching');return true}
 if(!cloneFrom){cloneFrom=[x,y];say('Sample set · Tap the spot to replace');return true}
 if(settings.stamps.length>=60){say('60 spots reached · Export a copy before continuing');return true}
 settings.stamps.push([...cloneFrom,x,y,+$('brush').value/100]);
 cloneFrom=null;say('Spot blended · Tap another source or undo');commit();return true;
}
function initLocal(){
 initLayers();
 $('clone').onchange=()=>{cloneFrom=null;$('placeLayer').checked=false;if($('clone').checked)say('Tap the texture to copy, then its destination')};
 on('clearSpots',()=>{settings.stamps=[];cloneFrom=null;commit()});
}
function micMeter(){
 if(!audioStream||!window.AudioContext)return;
 audioContext=new AudioContext();
 const analyser=audioContext.createAnalyser();
 analyser.fftSize=512;audioContext.createMediaStreamSource(audioStream).connect(analyser);
 const data=new Uint8Array(analyser.fftSize);
 function readLevel(){
  if(!audioContext||!audioStream){$('sound').hidden=true;return}
  analyser.getByteTimeDomainData(data);
  let sum=0;for(const x of data)sum+=(x-128)**2;
  $('sound').hidden=false;$('sound').value=Math.sqrt(sum/data.length)/128;
  requestAnimationFrame(readLevel);
 }
 readLevel();
}
function applyLayers(f,layers){
 const {width:w,height:h,data:p}=f;
 for(const [type,u,v,r,level] of layers){
  const cx=Math.round(u*(w-1)),cy=Math.round(v*(h-1)),R=Math.max(1,Math.round(Math.min(w,h)*r));
  const linear=type==='Gradient',heal=type==='Heal';
  let dx=0,dy=0;
  if(heal){
   // Match the perimeter to a disjoint, nearby texture patch.
   let best=Infinity;
   for(let a=0;a<32;a++)for(const step of [2.25,3.5,5]){
    const X=Math.round(Math.cos(a*Math.PI/16)*R*step),Y=Math.round(Math.sin(a*Math.PI/16)*R*step);
    if(cx+X<R||cy+Y<R||cx+X>=w-R||cy+Y>=h-R)continue;
    let cost=step*60;
    for(let b=0;b<40;b++){
     const x=cx+Math.round(Math.cos(b*Math.PI/20)*R),y=cy+Math.round(Math.sin(b*Math.PI/20)*R);
     if(x<0||y<0||x>=w||y>=h)continue;
     const i=(y*w+x)*4,k=i+4*(Y*w+X);
     for(let c=0;c<3;c++)cost+=(p[i+c]-p[k+c])**2;
    }
    if(cost<best){best=cost;dx=X;dy=Y}
   }
  }
  for(let y=linear?0:Math.max(0,cy-R);y<=Math.min(h-1,cy+R);y++){
   for(let x=linear?0:Math.max(0,cx-R);x<=(linear?w-1:Math.min(w-1,cx+R));x++){
    const amount=linear?clamp(.5+(cy-y)/(2*R),0,1):clamp((1-Math.hypot(x-cx,y-cy)/R)*(heal?5:1.8),0,1);
    if(!amount)continue;
    const i=(y*w+x)*4;
    const gain=2**(amount*level/100);
    for(let c=i;c<i+3;c++)p[c]=heal?p[c]+amount*(p[c+4*(dx+w*dy)]-p[c]):p[c]*gain;
   }
  }
 }
 return f;
}
function layerPoint(x,y){
 if(!$('placeLayer').checked)return false;
 if(moving()){say('Choose a still first');return true}
 if(settings.layers.length>=16){say('16 layers reached');return true}
 const type=$('layerType').value;
 settings.layers.push([type,x,y,+$('layerRadius').value/100,+$('layerEV').value]);
 commit();say(type+' · '+settings.layers.length);return true;
}
function layerList(){
 const sel=$('layerList');
 sel.replaceChildren();
 settings.layers.forEach(([type,x,y,r,level],i)=>{
  let option=document.createElement('option');
  option.value=String(i);option.textContent=(i+1)+' · '+type+(type==='Heal'?'':' · '+level/100+' EV');
  sel.append(option);
 });
 sel.value=String(settings.layers.length-1);
 $('layerRemove').disabled=$('layerRaise').disabled=!settings.layers.length;
}
function initLayers(){
 $('placeLayer').onchange=()=>{if($('placeLayer').checked)$('clone').checked=false};
 on('layerRemove',()=>{const n=+$('layerList').value;if(n>=0){settings.layers.splice(n,1);commit()}});
 on('layerRaise',()=>{const n=+$('layerList').value;if(n>=0&&settings.layers[n]){settings.layers.push(...settings.layers.splice(n,1));commit()}});
}
