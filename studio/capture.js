'use strict';
let cameraRequest=0;
let cameraStarting=false;
function unfreeze(){freeze=null;$('freeze').textContent='Freeze outside';$('freeze').classList.remove('on')}
function stopLive(){
 cameraRequest++;
 resetPreview();
 if(recording){stopRecording()}
 stopInterval();unfreeze();clearMotion();rack=null;cinemaGain=0;
 if(stream)stream.getTracks().forEach(t=>t.stop());
 stream=null;video.pause();video.srcObject=null;
 if(clip)URL.revokeObjectURL(clip);
 clip='';video.removeAttribute('src');video.load();
 $('hardware').textContent='Start the camera to detect manual controls.';
 $('start').textContent=lang?'कैमरा':'Camera';$('health').textContent='No active stream';
 kind=active<0?'SAMPLE':'STILL';previous=null;lastTiny=null;rewind=[];autoSince=0;refresh();
}
function rail(){
 $('film').replaceChildren();
 strip.forEach((item,i)=>{
  const btn=document.createElement('button');btn.title='Photo '+(i+1);btn.setAttribute('aria-label',btn.title);
  btn.classList.toggle('on',active===i&&!moving());
  btn.append(raster(item,100));btn.onclick=()=>{if(!recording&&!busy){stopLive();selectStill(i)}};
  $('film').append(btn);
 });
}
function add(c){
 strip.push(c);
 let pixels=strip.reduce((n,x)=>n+x.width*x.height,0);
 while(strip.length>16||pixels>27000000){
  const old=strip.shift();pixels-=old.width*old.height;
  if(active>=0)active--;
 }
}
function selectStill(i){
 if(!strip[i])return;
 active=i;still=strip[i];kind='STILL';previous=null;rail();thumbnails();refresh();
}
async function decode(file,limit){
 const url=URL.createObjectURL(file);
 try{
  const image=new Image();image.src=url;await image.decode();
  return raster(image,limit);
 }finally{URL.revokeObjectURL(url)}
}
function files(id,callback){
 $(id).onchange=safe(async e=>{
  const a=Array.from(e.target.files);e.target.value='';
  if(a.length)await callback(a);
 });
}
function hardware(track){
 const area=$('hardware');area.replaceChildren();
 const caps=track.getCapabilities?.()||{},cur=track.getSettings();
 const info=document.createElement('p');
 info.textContent=[track.label,cur.width+' × '+cur.height,(cur.frameRate||0).toFixed(1)+' fps'].join(' · ');area.append(info);
 let count=0;
 for(const [name,label,mode] of [
  ['zoom','Zoom'],['exposureCompensation','EV'],['exposureTime','Exposure time','exposureMode'],
  ['iso','ISO','exposureMode'],['focusDistance','Focus distance','focusMode'],
  ['colorTemperature','Temperature','whiteBalanceMode'],['sharpness','Sharpness'],['brightness','Brightness']]){
  let c=caps[name];
  if(!c||!(c.max>c.min)||mode&&!caps[mode]?.includes('manual'))continue;
  count++;
  const row=document.createElement('label'),slider=document.createElement('input'),out=document.createElement('output');row.className='row';
  Object.assign(slider,{type:'range',min:c.min,max:c.max,step:c.step||((c.max-c.min)/100),value:cur[name]??c.min});
  out.textContent=slider.value;slider.oninput=()=>out.textContent=slider.value;
  slider.onchange=safe(async()=>{
   const advanced={[name]:+slider.value};if(mode)advanced[mode]='manual';
   await track.applyConstraints({advanced:[advanced]});
   const actual=track.getSettings()[name];out.textContent=actual??'—';
   if(actual==null||Math.abs(actual-slider.value)>Math.max(.001,slider.step*.6))say('Requested value not applied');
   if(actual!=null)slider.value=actual;
  });
  row.append(label,slider,out);area.append(row);
 }
 if(caps.torch){
  const btn=document.createElement('button');btn.textContent='Torch';
  btn.onclick=safe(async()=>{await track.applyConstraints({advanced:[{torch:!track.getSettings().torch}]});btn.classList.toggle('on',!!track.getSettings().torch)});
  area.append(btn);
 }
 if(!count)area.append('Manual controls unavailable on this stream.');
}
async function startCamera(){
 if(cameraStarting)return;
 if(!navigator.mediaDevices?.getUserMedia)throw Error('Camera access unavailable here. Open in Chrome or import photos.');
 stopLive();
 const request=cameraRequest;
 const req={facingMode:{ideal:$('facing').value},width:{ideal:+$('res').value},frameRate:{ideal:30}};
 cameraStarting=true;
 try{
  const candidate=await navigator.mediaDevices.getUserMedia({video:req,audio:false});
  if(request!==cameraRequest||document.hidden){candidate.getTracks().forEach(t=>t.stop());return}
  stream=candidate;
  video.srcObject=stream;video.playbackRate=1;await video.play();
  if(request!==cameraRequest)return;
  kind='LIVE';liveLimit=800;fpsTime=performance.now();framesSeen=0;
  $('start').textContent=lang?'बंद':'Stop';
  hardware(stream.getVideoTracks()[0]);rail();say('Camera active · Tap the shutter to keep a frame');
 }catch(e){if(request===cameraRequest){stopLive();throw e}}
 finally{cameraStarting=false}
}
async function countdown(){
 for(let n=+$('timer').value;n>0;n--){say('Capture in '+n+' s');await wait(1000);if(document.hidden)throw Error('Timer cancelled')}
}
async function capture(){
 if(busy||recording)return;
 const src=source();busy=true;
 try{
  await countdown();
  if(src!==source())return;
  if(moving()&&video.readyState<2)throw Error('Wait for camera');
  add(raster(src,4096));
  if(moving())rail();else selectStill(strip.length-1);
  navigator.vibrate?.(18);say('Frame in strip · Export to keep it');
 }finally{busy=false}
}
async function stack(burst){
 if(recording||busy)return;
 busy=true;
 try{
  const mode=$('merge').value;
  let frames=[];const maxEdge=['Drizzle','Fusion'].includes(mode)?960:1280;
  if(burst){
   if(!moving())throw Error('Use Camera or import a playing clip first');
   const session=stream||clip;
   await countdown();
   const sweep=await bracket(stream?.getVideoTracks()[0],mode);
   if(!sweep&&stream&&['Focus','Fusion'].includes(mode))throw Error('Camera cannot bracket here. Import a matching sequence.');
   try{for(let j=0;j<5;j++){
    if(sweep)await sweep.set(j);
    if(session!==(stream||clip)||document.hidden)throw Error('Burst cancelled');
    say('Hold steady · '+(j+1)+' / 5');
    frames.push(frame(raster(video,maxEdge)));await wait(140);
   }}finally{if(sweep)await sweep.restore()}
  }else frames=strip.slice(-7).map(c=>frame(raster(c,maxEdge)));
  say('Aligning frames…');await wait(45);
  const result=mode==='Drizzle'?drizzle(frames):mode==='Fusion'?await imageJob('fuse',[frames,mode]):fuse(frames,mode);
  stopLive();add(from(result));selectStill(strip.length-1);
  say(mode==='Best'?'Selected frame '+(result.index+1):mode+' · '+result.used+' frames aligned');
 }finally{busy=false}
}
function stopInterval(){
 clearInterval(interval);interval=0;$('lapse').textContent='Start interval photos';
}
let audioStream=null,audioContext=null;
function stopRecording(){if(recorder?.state==='recording')recorder.stop();recording=false;releaseMic()}
function releaseMic(){
 if(audioStream)audioStream.getTracks().forEach(t=>t.stop());
 audioStream=null;audioContext?.close();audioContext=null;
}
async function record(){
 if(recording){stopRecording();return}
 if(!moving())throw Error('Start a camera or import a video');
 if(!window.MediaRecorder||!picture.captureStream)throw Error('This browser cannot record canvas video');
 if(busy||recorder)return;
 busy=true;
 let output;
 try{
  held=false;$('original').classList.remove('on');
  if($('mic').checked)audioStream=await navigator.mediaDevices.getUserMedia({audio:true});
  if(!moving()||document.hidden)throw Error('Capture interrupted');
  if(audioStream)micMeter();
  if(freeze)liveLimit=+$('videoSize').value;
  const limit=freeze?Math.max(freeze.width,freeze.height):+$('videoSize').value;
  const first=compose(video,limit,false,true);
  recordCanvas=canvas(Math.max(2,first.width&~1),Math.max(2,first.height&~1));
  ctx(recordCanvas).drawImage(first,0,0,recordCanvas.width,recordCanvas.height);
  output=recordCanvas.captureStream(+$('fps').value);
  if(audioStream)output.addTrack(audioStream.getAudioTracks()[0]);
  const type=['video/webm;codecs=vp8,opus','video/webm','video/mp4'].find(t=>MediaRecorder.isTypeSupported(t));
  if(!type)throw Error('No supported recorder format');
  const r=new MediaRecorder(output,{mimeType:type,videoBitsPerSecond:+$('mbps').value*1e6});
  recorder=r;
  const chunks=[];let bytes=0,failed=false;
  const journal=$('protectClip').checked?await newJournal(type):null;
  if(!moving()||document.hidden)throw Error('Capture interrupted');
  r.ondataavailable=e=>{if(e.data.size){chunks.push(e.data);if(journal)journal.append(e.data);bytes+=e.data.size;if(bytes>95000000&&r.state==='recording')stopRecording()}};
  r.onerror=()=>{failed=true;releaseMic();say('Video recording failed')};
  r.onstop=safe(async()=>{
   output.getTracks().forEach(t=>t.stop());releaseMic();recording=false;recordCanvas=null;
   $('record').classList.remove('live');$('record').textContent=lang?'● वीडियो':'● Video';
   $('videoSize').disabled=false;unfreeze();
   try{if(journal)await journal.flush()}finally{recorder=null}
   if(failed||!bytes)throw Error('Empty recording');
   await deliver(new Blob(chunks,{type}),fileName(type.startsWith('video/mp4')?'mp4':'webm'));
  });
  r.start(500);recording=true;$('record').classList.add('live');$('record').textContent='■ Stop';$('videoSize').disabled=true;
  say('Recording · '+recordCanvas.width+' × '+recordCanvas.height+' · '+(audioStream?'microphone':'silent'));
 }catch(e){
  output?.getVideoTracks().forEach(t=>t.stop());
  releaseMic();recording=false;recordCanvas=null;recorder=null;throw e;
 }finally{busy=false}
}
function initCapture(){
 files('file',async a=>{
  if(busy||recording)throw Error('Finish the current capture first');
  stopLive();
  if(a[0].type.startsWith('video/')){
   clip=URL.createObjectURL(a[0]);video.src=clip;video.loop=true;video.playbackRate=+$('speed').value;
   try{await video.play()}catch(e){stopLive();throw e}
   kind='CLIP';say('Looping · Video export is silent unless you enable the microphone');return;
  }
  busy=true;let loaded=0;
  try{
   for(const file of a.slice(0,16)){
    try{add(await decode(file,a.length>1?1600:4096));loaded++}catch{}
   }
   if(!loaded)throw Error('Cannot read these images');
   selectStill(strip.length-1);say(loaded+' of '+a.length+' loaded · '+strip.length+' in strip');
  }finally{busy=false}
 });
 on('start',async()=>{if(recording||busy)return;if(moving()){stopLive();say('Camera or clip closed')}else await startCamera()});
 on('switch',async()=>{if(recording||busy||cameraStarting)return;$('facing').selectedIndex=1-$('facing').selectedIndex;await startCamera()});
 on('shutter',capture);on('record',record);
 on('stack',()=>stack(false));on('burst',()=>stack(true));
 const notes={Glass:'Suppress moving reflections using three or more aligned views. Fixed glare will remain.',Astro:'Align stars, reject bright outliers and lift faint details. Use a tripod and at least three short sky exposures.',Drizzle:'Experimental 2× reconstruction. Needs a static subject with tiny camera movements. More pixels do not guarantee extra detail.',Best:'Ranks detail and clipping. Does not check faces.',Clean:'Average stable pixels to reduce noise.',Night:'Merge stable pixels and brighten shadows. Brace the camera.', 'Star trails':'Brightest-pixel stack without alignment. Use a tripod and spaced exposures.',Fusion:'Blend bracketed inputs using midtone weights. Provide different exposures for best results.',Focus:'Select sharper pixels from a focus sweep.',Erase:'Median stack to suppress moving people. Use three or more frames.',Ghost:'Average movement into translucent trails.',Trails:'Retain the brightest pixels for light painting.'};
 $('merge').onchange=()=>$('explain').textContent=notes[$('merge').value];$('merge').onchange();
 on('recover',()=>{
  if(recording||busy)return;
  if(!rewind.length)throw Error('Enable Rewind under Camera and let the preview run');
  const saved=rewind.slice();stopLive();saved.forEach(add);selectStill(strip.length-1);say('Pick a moment from the strip');
 });
 on('freeze',()=>{
  if(!moving())throw Error('Open a video or start the camera');
  if(freeze){unfreeze();return}
  if(!recording)liveLimit=+$('videoSize').value;
  freeze=frame(raster(video,recording?+$('videoSize').value:liveLimit,settings));
  $('freeze').textContent='Unfreeze';$('freeze').classList.add('on');refresh();
 });
 on('play',async()=>{if(!clip)throw Error('Import a video file first');if(video.paused)await video.play();else video.pause()});
 $('ramp').onchange=$('speed').onchange=()=>{if(clip)video.playbackRate=+$('speed').value};
 on('lapse',()=>{
  if(interval){stopInterval();return}
  if(!moving())throw Error('Start the camera or play a clip first');
  let n=0;interval=setInterval(()=>{if(!moving()||document.hidden){stopInterval();return}
   add(raster(video,1280));rail();say('Interval frame '+(++n)+' / 12');if(n===12)stopInterval();
  },+$('interval').value*1000);$('lapse').textContent='Stop interval';
 });
 on('empty',()=>{strip=[];active=-1;still=sample();if(!moving())kind='SAMPLE';rail();thumbnails();refresh();say('Strip cleared')});
 document.addEventListener('visibilitychange',()=>{
  if(!document.hidden)return;
  if(stream)stopLive();else{cameraRequest++;if(clip){if(recording)stopRecording();video.pause()}}
 });
 window.addEventListener('pagehide',()=>{if(moving())stopLive();else cameraRequest++});
}
