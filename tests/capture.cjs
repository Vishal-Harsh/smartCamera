const assert=require('node:assert/strict');
const fs=require('node:fs');
const vm=require('node:vm');
const requests=[];
const element={value:'1280',classList:{add(){},remove(){}},replaceChildren(){},append(){}};
const video={play:async()=>{},pause(){},load(){},removeAttribute(){}};
const document={hidden:false,createElement:()=>({})};
const navigator={mediaDevices:{getUserMedia:()=>new Promise(resolve=>requests.push(resolve))}};
const context=vm.createContext({
 document,navigator,video,performance,$:()=>element,window:{MediaRecorder:true},
 active:-1,strip:[],stream:null,clip:null,kind:'SAMPLE',recording:false,busy:false,
 recorder:null,recordCanvas:null,interval:0,clearInterval,lang:0,freeze:null,
 rack:null,cinemaGain:0,previous:null,lastTiny:null,rewind:[],autoSince:0,
 liveLimit:0,fpsTime:0,framesSeen:0,held:false,
 resetPreview(){},clearMotion(){},refresh(){},say(){},moving:()=>!!context.stream,
 compose:()=>({width:4,height:4}),ctx:()=>({drawImage(){}}),
 Blob,safe:fn=>fn,fileName:extension=>'recording.'+extension,
 MediaRecorder:class{
  static isTypeSupported(){return true}
  constructor(){throw Error('Recorder unavailable')}
 },
});
const app=vm.runInContext(fs.readFileSync('studio/capture.js','utf8')+
 '\n({startCamera,stopLive,record})',context);
function stream(){
 const track={stops:0,stop(){this.stops++},getSettings:()=>({})};
 return {track,getTracks:()=>[track],getVideoTracks:()=>[track]};
}
(async()=>{
 const first=app.startCamera(),second=app.startCamera();
 assert.equal(requests.length,1,'An overlapping permission request can be denied by the WebView');
 const live=stream();
 requests[0](live);await Promise.all([first,second]);
 assert.equal(context.stream,live);

 const output=stream();
 context.canvas=()=>({width:4,height:4,captureStream:()=>output});
 context.picture={captureStream:()=>output};
 await assert.rejects(app.record(),/Recorder unavailable/);
 assert.equal(output.track.stops,1,'Canvas stream leaked during startup');
 assert.equal(context.recordCanvas,null);

 const recorded=stream();
 context.canvas=()=>({width:4,height:4,captureStream:()=>recorded});
 let finish,delivered;
 context.deliver=(blob,name)=>{delivered={blob,name}};
 context.MediaRecorder=class{
  static isTypeSupported(){return true}
  start(){this.state='recording'}
  stop(){
   this.state='inactive';
   this.ondataavailable({data:new Blob(['frame'])});
   finish=this.onstop();
  }
 };
 await app.record();
 assert.equal(context.recording,true);
 await app.record();
 await finish;
 assert.equal(delivered.name,'recording.webm');
 assert.equal(delivered.blob.size,5);
 assert.equal(recorded.track.stops,1);

 app.stopLive();
 assert.equal(live.track.stops,1,'Stop failed to release the active stream');

 const cancelled=app.startCamera();
 app.stopLive();
 const stale=stream();
 requests[1](stale);await cancelled;
 assert.equal(stale.track.stops,1,'Cancelled permission request left its stream running');
 assert.equal(context.stream,null);
 const retry=app.startCamera(),replacement=stream();
 requests[2](replacement);await retry;
 assert.equal(context.stream,replacement,'Camera could not restart after a cancellation');
 app.stopLive();
 console.log('Studio releases stale camera requests and failed recorder tracks and still exports recordings');
})().catch(error=>{console.error(error);process.exitCode=1});
