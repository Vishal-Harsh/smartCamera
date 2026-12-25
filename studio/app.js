'use strict';
const $=id=>document.getElementById(id), all=sel=>Array.from(document.querySelectorAll(sel));
const canvas=(w,h)=>Object.assign(document.createElement('canvas'),{width:w,height:h});
const ctx=c=>c.getContext('2d',{willReadFrequently:true});
const img=f=>new ImageData(f.data,f.width,f.height);
const frame=c=>ctx(c).getImageData(0,0,c.width,c.height);
const from=f=>{let c=canvas(f.width,f.height);ctx(c).putImageData(img(f),0,0);return c};
const copy=o=>JSON.parse(JSON.stringify(o));
const wait=ms=>new Promise(r=>setTimeout(r,ms));
const say=m=>$('status').textContent=m;
const safe=fn=>async(...args)=>{try{return await fn(...args)}catch(e){say(e.message||'Action unavailable');console.error(e)}};
const on=(id,func)=>$(id).onclick=safe(func);
const range=(n,min,max)=>typeof n==='number'&&Number.isFinite(n)&&n>=min&&n<=max;
const read=(k,initial)=>{try{return JSON.parse(localStorage.getItem('sc3-'+k))??initial}catch{return initial}};
const write=(k,v)=>{try{localStorage.setItem('sc3-'+k,JSON.stringify(v))}catch{say('Storage disabled · Use Save JSON instead')}};
const picture=$('picture'),video=$('video'),overlay=$('overlay');
let settings=copy(defaults),lut=null,historyList=[],future=[],last='',favs=read('stars',[]),recipes=read('recipes',[]);
let still,stream,clip='',kind='SAMPLE',strip=[],active=-1,held=false,previous=null,freeze=null;
let pending=0,lang=0,levelAngle=0,motion=0,lastTime=0,autoSince=0,rewind=[],lastBuffer=0;
let recorder=null,recording=false,recordCanvas,interval=0,busy=false,liveLimit=800,framesSeen=0,fpsTime=0;
const moving=()=>!!(stream||clip);
const source=()=>moving()?video:still;
const dims=s=>[s.videoWidth||s.width,s.videoHeight||s.height];
function sample(){
 const c=canvas(1440,960),g=ctx(c);
 const grad=(y,h,...colors)=>{const a=g.createLinearGradient(0,y,0,h);colors.forEach((v,i)=>a.addColorStop(i/(colors.length-1),v));return a};
 g.fillStyle=grad(0,640,'#234771','#86a7bf','#ffbd86','#f4744e');g.fillRect(0,0,1440,680);
 g.fillStyle='#fff4bf';g.beginPath();g.arc(955,368,119,0,Math.PI*2);g.fill();
 let rand=54,random=()=>((rand=Math.imul(1664525,rand)+1013904223>>>0)/4294967296);
 for(let n=0;n<5;n++){
  g.fillStyle=['#927889','#725f79','#514e6c','#303f59','#172d43'][n];
  g.beginPath();g.moveTo(0,672);
  for(let j=0;j<=1440;j+=3){
   let z=100*Math.sin(j/227+n*.44)+44*Math.sin(j/72+n)+15*Math.sin(j/24+n*3)+random()*8;
   g.lineTo(j,418+49*n-z*(1-n*.13)-Math.max(0,260-j)*.6);
  }g.lineTo(1440,672);g.fill();
 }
 g.fillStyle=grad(650,960,'#faac76','#7f7884','#153956');g.fillRect(0,650,1440,310);
 for(let n=0;n<5000;n++){
  const x=random()*1440,y=650+random()*310;
  g.fillStyle=Math.abs(x-955)<(y-620)*random()?'#ffe1988a':random()>.5?'#ffc18955':'#152d4a55';
  g.fillRect(x,y,random()*42,random()*3);
 }
 g.fillStyle='#102437';
 for(let n=0;n<170;n++){
  let x=random()*505,base=830-x*.26,h=(.28+random())*(420-x*.7);
  g.fillRect(x-3,base-1,8,960-base);
  for(let i=0;i<6;i++){let y=base-h+i*h*.12,w=(i+3)*h*.022;g.beginPath();g.moveTo(x,y);g.lineTo(x-w,y+h*.41);g.lineTo(x+w,y+h*.41);g.fill()}
 }
 g.fillStyle='#132738';g.beginPath();g.moveTo(0,740);g.lineTo(600,740);g.lineTo(850,960);g.lineTo(0,960);g.fill();
 g.fillStyle='#fff6ce';g.beginPath();g.moveTo(1050,745);g.lineTo(1050,583);g.lineTo(955,745);g.fill();
 g.fillStyle='#eee1bb';g.beginPath();g.moveTo(1061,745);g.lineTo(1061,617);g.lineTo(1118,745);g.fill();
 g.fillStyle='#102030';g.beginPath();g.moveTo(938,751);g.lineTo(1137,751);g.lineTo(1102,775);g.lineTo(969,775);g.fill();
 return c;
}
function raster(src,limit,s=defaults,target=null){
 let [w,h]=dims(src);
 if(!w||!h)throw Error('Wait for the first frame');
 const swap=s.angle%180!==0;
 let W=swap?h:w,H=swap?w:h;
 if(s.ratio!=='Source'){
  let [x,y]=s.ratio.split(':').map(Number);
  if(W/H>x/y)W=H*x/y;else H=W*y/x;
 }
 const scale=Math.min(1,limit/Math.max(W,H),Math.sqrt(10000000/(W*H)));
 const width=Math.max(1,Math.round(W*scale)),height=Math.max(1,Math.round(H*scale));
 const c=target||canvas(width,height);
 if(c.width!==width)c.width=width;
 if(c.height!==height)c.height=height;
 const g=ctx(c);
 if(target)g.clearRect(0,0,width,height);
 g.save();
 g.translate(c.width/2,c.height/2);g.scale(s.flip?-1:1,1);
 const a=s.Straighten*Math.PI/180;
 g.rotate(s.angle*Math.PI/180+a);
 const cover=Math.cos(a)+Math.abs(Math.sin(a))*Math.max(W/H,H/W);
 const z=scale*s.Zoom/100*cover;
 g.scale(z,z);
 g.drawImage(src,-w/2+(0.5-s.cx)*w*(1-100/s.Zoom),-h/2+(0.5-s.cy)*h*(1-100/s.Zoom));
 g.restore();
 return c;
}
let previewCanvas=null,previewPixels=null;
const adjustmentKeys=Object.values(controls).flatMap(Object.keys);
function compose(src,limit,org=false,live=false,reusePreview=false){
 const base=raster(src,limit,org?defaults:settings,
  reusePreview?(previewCanvas??=canvas(1,1)):null);
 if(org)return base;
 if(live)compensate(base);
 const config=live?cinematic(settings):settings;
 const plain=config.look==='Original'&&!lut&&!config.match&&adjustmentKeys.every(key=>config[key]===defaults[key]);
 if(reusePreview&&plain&&!freeze){
  previous=null;
  return base;
 }
 const f=frame(base);
 if(!live&&settings.layers.length)applyLayers(f,settings.layers);
 if(!live&&settings.stamps.length)stamp(f,settings.stamps);
 if(live&&freeze){
  if(f.width!==freeze.width||f.height!==freeze.height)unfreeze();
  else{
   let rad=+$('motionRadius').value/100;
   for(let y=0;y<f.height;y++)for(let x=0;x<f.width;x++){
    let t=clamp((Math.hypot((x-f.width*settings.cx),(y-f.height*settings.cy))/Math.min(f.width,f.height)-rad)*30,0,1);
    if(t>0)for(let k=4*(y*f.width+x),i=k;i<k+3;i++)f.data[i]+=(freeze.data[i]-f.data[i])*t;
   }
  }
 }
 if(reusePreview&&!plain&&previewPixels?.length!==f.data.length)
  previewPixels=new Uint8ClampedArray(f.data.length);
 const result=plain?f:processFrame(f,config,lut,live?previous:null,reusePreview?previewPixels:null);
 if(live)previous=f.data;
 ctx(base).putImageData(img(result),0,0);return base;
}
function fit(){
 const box=$('view').getBoundingClientRect(),k=Math.min(box.width/picture.width,box.height/picture.height);
 Object.assign($('surface').style,{width:picture.width*k+'px',height:picture.height*k+'px'});
}
new ResizeObserver(fit).observe($('view'));
let lastCheck=0,lastTiny=null,overlayKey=null,guideCanvas=null,motionCanvas=null;
function guides(now){
 const w=picture.width,h=picture.height;
 const gridOn=$('grid').checked,levelOn=$('level').checked;
 const falseColours=$('scopeType').value==='False colour';
 const zebra=$('zebra').checked,peaking=$('edges').checked;
 const dynamic=falseColours||zebra||peaking||(follow&&moving());
 const key=[w,h,gridOn,levelOn,levelOn?levelAngle:0].join('/');
 if(dynamic||overlayKey!==key){
  overlayKey=dynamic?null:key;
  if(overlay.width!==w)overlay.width=w;
  if(overlay.height!==h)overlay.height=h;
  const g=ctx(overlay);
  g.clearRect(0,0,w,h);
  const pixels=dynamic&&(falseColours||zebra||peaking)?frame(picture):null;
  g.lineWidth=Math.max(1,w/700);g.strokeStyle='#ffffff88';
  if(falseColours)g.putImageData(img(falseColour(pixels)),0,0);
  if(gridOn){
   for(let i of [1,2]){g.beginPath();g.moveTo(w*i/3,0);g.lineTo(w*i/3,h);g.moveTo(0,h*i/3);g.lineTo(w,h*i/3);g.stroke()}
  }
  if(levelOn){
   g.save();g.translate(w/2,h/2);g.rotate(-levelAngle*Math.PI/180);
   g.strokeStyle=Math.abs(levelAngle)<1.5?'#a1ffba':'#ffb465';g.lineWidth=4;g.beginPath();g.moveTo(-w*.16,0);g.lineTo(w*.16,0);g.stroke();g.restore();
  }
  if(follow&&moving()){
   g.strokeStyle='#b5f7cc';g.lineWidth=2;g.strokeRect(follow.x*w-24,follow.y*h-24,48,48);
  }
  if(zebra||peaking){
   const p=pixels.data;
   for(let y=0;y<h;y+=2)for(let x=0;x<w-2;x+=2){
    const k=4*(y*w+x),L=luma(p,k);
    if(zebra&&L>242&&(x+y)%16<8)g.fillStyle='#0d0d0db0';
    else if(peaking&&Math.abs(L-luma(p,k+8))>65)g.fillStyle='#f75f37';else continue;
    g.fillRect(x,y,2,2);
   }
  }
 }
 if(moving()&&now-lastCheck<280)return;
 lastCheck=now;
 const f=frame(raster(picture,240,defaults,guideCanvas??=canvas(1,1))),m=analyze(f);
 renderScope(f);
 const tiny=frame(raster(video.videoWidth&&moving()?video:picture,48,defaults,motionCanvas??=canvas(1,1))).data;
 motion=0;
 if(lastTiny?.length===tiny.length){
  for(let i=0;i<tiny.length;i+=4)motion+=Math.abs(luma(tiny,i)-luma(lastTiny,i));
  motion/=tiny.length/4;
 }
 lastTiny=tiny;
 if(moving())exposureRamp(m);
 $('tip').textContent=director(m,motion)[lang];
 const gh=ctx($('hist'));gh.clearRect(0,0,120,40);gh.globalCompositeOperation='screen';
 const max=Math.max(...m.rgb,1);
 for(let c=0;c<3;c++){gh.fillStyle=['#fc675e','#64eb9f','#72a4ff'][c];for(let i=0;i<64;i++)gh.fillRect(i*1.875,40,1.8,-38*Math.sqrt(m.rgb[64*c+i]/max))}
 if(stream&&$('stable').checked&&!busy&&!recording){
  if(motion>3||m.detail<2)autoSince=0;
  else if(!autoSince)autoSince=now;
  else if(now-autoSince>1500){$('stable').checked=false;autoSince=0;safe(capture)()}
 }
}
function render(){
 if(moving()&&video.readyState<2)return;
 if(moving())advanceFocus(performance.now());
 const now=performance.now(),limit=recording?+$('videoSize').value:moving()?liveLimit:1350;
 const c=compose(source(),limit,held,moving(),moving()&&!recording);
 if(picture.width!==c.width||picture.height!==c.height){picture.width=c.width;picture.height=c.height;fit()}
 ctx(picture).drawImage(c,0,0);
 if(recording&&recordCanvas)ctx(recordCanvas).drawImage(c,0,0,recordCanvas.width,recordCanvas.height);
 $('flag').textContent=recording?'● REC':held?'ORIGINAL':kind;
 $('size').textContent=dims(source()).join(' × ');
 guides(now);
 if(moving()&&$('rewind').checked&&now-lastBuffer>200){
  lastBuffer=now;rewind.push(raster(video,800));if(rewind.length>12)rewind.shift();
 }
 if(moving()){
  framesSeen++;
  if(now-fpsTime>1500){
   let rate=framesSeen*1000/(now-fpsTime);
   $('health').textContent=rate.toFixed(1)+' fps · '+c.width+' × '+c.height+' preview · '+strip.length+' photos in memory';
   if(!recording&&!freeze&&fpsTime>0&&rate<13)liveLimit=Math.max(360,liveLimit-120);
   fpsTime=now;framesSeen=0;
  }
 }
}
function refresh(){
 if(!pending)pending=requestAnimationFrame(()=>{pending=0;safe(render)()});
}
let previewRequest=null,previewFrameReady=false;
function resetPreview(){
 if(previewRequest!==null)video.cancelVideoFrameCallback?.(previewRequest);
 previewRequest=null;
 previewFrameReady=false;
 previewCanvas=previewPixels=guideCanvas=motionCanvas=null;
}
function tick(now){
 if(clip&&video.duration>0&&Number.isFinite(video.duration)&&$('ramp').value!=='off'){
  const rate=rampRate($('ramp').value,video.currentTime/video.duration,+$('speed').value);
  if(Math.abs(video.playbackRate-rate)>.03)video.playbackRate=rate;
 }
 if(moving()&&!video.paused&&!document.hidden){
  const frameClock=!recording&&typeof video.requestVideoFrameCallback==='function';
  if(frameClock&&previewRequest===null){
   previewRequest=video.requestVideoFrameCallback(()=>{
    previewRequest=null;
    previewFrameReady=true;
   });
  }
  if((!frameClock||previewFrameReady)&&now-lastTime>=1000/(recording?+$('fps').value:30)-2){
   lastTime=now;previewFrameReady=false;refresh();
  }
 }
 requestAnimationFrame(tick);
}
function sync(){
 layerList();
 for(const el of all('[data-control]')){el.value=settings[el.dataset.control];el.nextElementSibling.textContent=el.value}
 $('amount').value=settings.amount;$('percent').textContent=settings.amount+'%';
 $('current').textContent=settings.look+(settings.match?' + Match':'')+(lut?' + LUT':'');
 $('ratio').value=settings.ratio;
 $('undo').disabled=!historyList.length;$('redo').disabled=!future.length;
 $('favourite').textContent=favs.includes(settings.look)?'★':'☆';
 for(let el of all('#presets button'))el.classList.toggle('on',el.dataset.name===settings.look);
 refresh();
}
function commit(){
 held=false;$('original').classList.remove('on');
 const n=JSON.stringify(settings);
 if(last&&last!==n){historyList.push(last);if(historyList.length>60)historyList.shift();future=[]}
 last=n;sync();
}
function travel(a,b){
 if(!a.length)return;
 b.push(last);last=a.pop();settings=JSON.parse(last);sync();
}
function choose(name){settings.look=name;settings.match=null;commit()}
// Keep legacy formulas available for saved projects and imported recipes.
const studioLooks=[
 'Original','Studio Skin','Cloud Silk','Amber Horizon','Cinema Jade',
 'Midnight Harbour','Faded Sunday','Old Port','Slide 64','Graphite'
];
let thumbnailSource=null;
let thumbnailFrame=null;
const thumbnailCache=new Map();
function thumbnails(){
 const div=$('presets');
 div.replaceChildren();
 const category=$('category').value;
 if(thumbnailSource!==still){
  thumbnailSource=still;
  thumbnailFrame=null;
  thumbnailCache.clear();
 }
 for(const name of studioLooks){
  if(category==='Favourites'&&!favs.includes(name))continue;
  if(!thumbnailCache.has(name)){
   thumbnailFrame??=frame(raster(still,112));
   const pixels=name==='Original'?thumbnailFrame:processFrame(thumbnailFrame,{...defaults,look:name});
   thumbnailCache.set(name,from(pixels));
  }
  const button=document.createElement('button');
  button.dataset.name=name;
  button.append(thumbnailCache.get(name),name);
  button.onclick=()=>choose(name);
  button.classList.toggle('on',name===settings.look);
  div.append(button);
 }
 if(!div.children.length)div.textContent='Tap ☆ to bookmark a look.';
}
function initUi(){
 for(let btn of all('nav button'))btn.onclick=()=>{
  for(let n of all('nav button')){n.classList.toggle('on',n===btn);$(n.dataset.tab).hidden=n!==btn}
  $('panel').scrollTop=0;
 };
 for(const [section,fields] of Object.entries(controls)){
  let details=document.createElement('details'),sum=document.createElement('summary');sum.textContent=section;
  details.append(sum);details.open=section==='Light';$('sliders').append(details);
  for(const [k,spec] of Object.entries(fields)){
   const [min,max,step=1]=Array.isArray(spec)?spec:[-spec,spec];
   const l=document.createElement('label'),input=document.createElement('input');l.className='row';
   Object.assign(input,{type:'range',min,max,step});input.dataset.control=k;
   input.oninput=()=>{settings[k]=+input.value;input.nextElementSibling.textContent=input.value;refresh()};
   input.onchange=commit;l.append(k,input,document.createElement('output'));details.append(l);
  }
 }
 $('amount').oninput=e=>{settings.amount=+e.target.value;$('percent').textContent=settings.amount+'%';refresh()};
 $('amount').onchange=commit;
 $('ratio').onchange=e=>{settings.ratio=e.target.value;commit()};
 $('category').onchange=thumbnails;
 on('random',()=>{choose(studioLooks[1+Math.floor(Math.random()*(studioLooks.length-1))])});
 on('favourite',()=>{let name=settings.look;favs=favs.includes(name)?favs.filter(x=>x!==name):[...favs,name];write('stars',favs);if($('category').value==='Favourites')thumbnails();sync()});
 on('undo',()=>travel(historyList,future));on('redo',()=>travel(future,historyList));
 on('reset',()=>{$('cinema').checked=false;rack=null;settings=copy(defaults);lut=null;$('lutName').textContent='No LUT active';commit()});
 on('rotate',()=>{settings.angle=(settings.angle+90)%360;commit()});
 on('flip',()=>{settings.flip=!settings.flip;commit()});
 on('auto',()=>{
  const m=analyze(frame(raster(source(),320)));
  settings.Exposure=Math.round(clamp(Math.log2(118/Math.max(1,m.avg)),-1.5,1.5)*10)/10;
  settings.Shadows=Math.round(45*Math.min(1,m.low*4));settings.Highlights=-Math.round(60*Math.min(1,m.high*5));
  settings.Contrast=Math.round(clamp(52-m.std,-15,25));commit();
 });
 $('surface').onclick=e=>{
  clearMotion();const r=$('surface').getBoundingClientRect();
  if(localPoint(clamp((e.clientX-r.left)/r.width,0,1),clamp((e.clientY-r.top)/r.height,0,1)))return;
  if(moving()&&$('cinema').checked&&!$('track').checked){
   rack={x:settings.cx,y:settings.cy,tx:clamp((e.clientX-r.left)/r.width,0,1),ty:clamp((e.clientY-r.top)/r.height,0,1),time:performance.now()};
   return;
  }
  settings.cx=clamp((e.clientX-r.left)/r.width,0,1);settings.cy=clamp((e.clientY-r.top)/r.height,0,1);commit();
  say('Centre set · '+Math.round(settings.cx*100)+'%, '+Math.round(settings.cy*100)+'%');
 };
 on('original',()=>{if(recording)return;held=!held;$('original').classList.toggle('on',held);refresh()});
 for(const id of ['grid','zebra','edges','motionRadius'])$(id).oninput=refresh;
 $('rewind').onchange=()=>{rewind=[]};
 $('stable').onchange=()=>{autoSince=0};
 $('level').onchange=safe(async()=>{
  if($('level').checked&&window.DeviceOrientationEvent?.requestPermission)await DeviceOrientationEvent.requestPermission();
  if($('level').checked&&!window.DeviceOrientationEvent){$('level').checked=false;throw Error('Orientation sensor unavailable')}
  refresh();
 });
 window.addEventListener('deviceorientation',e=>{if(e.gamma!==null){levelAngle=e.gamma;if($('level').checked&&!moving())refresh()}});
}
