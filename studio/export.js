'use strict';
const fileName=ext=>'smartCamera-'+Date.now()+'.'+ext;
async function deliver(blob,name){
 if(!blob||!blob.size)throw Error('Nothing to export');
 if(window.StudioOutput){
  if(!StudioOutput.begin(name,blob.size))throw Error('Finish the previous save or choose a smaller file');
  try{
   for(let i=0;i<blob.size;i+=49152){
    let bytes=new Uint8Array(await blob.slice(i,i+49152).arrayBuffer());
    if(!StudioOutput.append(btoa(String.fromCharCode(...bytes))))throw Error('Cannot write export');
   }
   StudioOutput.finish();say('Choose a destination');return;
  }catch(e){StudioOutput.cancel();throw e}
 }
 const a=document.createElement('a');a.href=URL.createObjectURL(blob);a.download=name;
 document.body.append(a);a.click();a.remove();setTimeout(()=>URL.revokeObjectURL(a.href),60000);
 say('Export requested · '+name);
}
function encodeImage(c){
 const type='image/'+$('format').value.toLowerCase();
 return new Promise((resolve,reject)=>c.toBlob(blob=>blob?resolve(blob):reject(Error('Image encoding failed')),type,+$('quality').value/100));
}
const crcTable=Array.from({length:256},(_,i)=>{
 for(let j=0;j<8;j++)i=i&1?0xedb88320^(i>>>1):i>>>1;return i>>>0;
});
async function zip(entries){
 let offset=0,dirSize=0;const body=[],dir=[];
 for(const [name,blob] of entries){
  let data=new Uint8Array(await blob.arrayBuffer()),crc=0xffffffff;
  for(let i of data)crc=crcTable[(crc^i)&255]^(crc>>>8);
  const label=new TextEncoder().encode(name);
  for(const central of [false,true]){
   const buf=new Uint8Array(central?46:30),v=new DataView(buf.buffer);
   let pos=0;
   const u16=n=>{v.setUint16(pos,n,true);pos+=2},u32=n=>{v.setUint32(pos,n,true);pos+=4};
   u32(central?0x02014b50:0x04034b50);if(central)u16(20);
   u16(20);u16(0);u16(0);u16(0);u16(33);u32(crc^0xffffffff);
   u32(data.length);u32(data.length);u16(label.length);u16(0);
   if(central){u16(0);u16(0);u16(0);u32(0);u32(offset);dir.push(buf,label);dirSize+=buf.length+label.length}
   else body.push(buf,label,blob);
  }
  offset+=30+label.length+data.length;
 }
 const end=new DataView(new ArrayBuffer(22));
 end.setUint32(0,0x06054b50,true);end.setUint16(8,entries.length,true);end.setUint16(10,entries.length,true);
 end.setUint32(12,dirSize,true);end.setUint32(16,offset,true);
 return new Blob([...body,...dir,end],{type:'application/zip'});
}
function validateRecipe(obj){
 if(obj?.version!==1||!obj.grade)throw Error('Unknown recipe');
 const a={layers:[],...Object.fromEntries(Object.keys(controls.Optics).map(k=>[k,0])),...obj.grade};
 for(const [key,v] of Object.entries(defaults)){
  if(key==='layers'){
   if(!Array.isArray(a.layers)||a.layers.length>16||a.layers.some(row=>!Array.isArray(row)||row.length!==5||
    !['Radial','Gradient','Heal'].includes(row[0])||!range(row[1],0,1)||!range(row[2],0,1)||!range(row[3],.01,.24)||!range(row[4],-200,200)))throw Error('Invalid layer');
  }else if(key==='stamps'){
   if(!Array.isArray(a.stamps)||a.stamps.length>60||a.stamps.some(row=>!Array.isArray(row)||row.length!==5||!row.every(x=>range(x,0,1))||row[4]>.12))throw Error('Invalid retouch mask');
  }else if(key==='match'){
   if(a.match!==null&&(!Array.isArray(a.match)||a.match.length!==6||!a.match.every(n=>range(n,-255,255))))throw Error('Invalid match');
  }else if(typeof v!==typeof a[key]||typeof v==='number'&&!Number.isFinite(a[key]))throw Error('Incomplete recipe');
 }
 if(!Object.hasOwn(looks,a.look)||![0,90,180,270].includes(a.angle)||!range(a.cx,0,1)||!range(a.cy,0,1)||!range(a.amount,0,100)||!Array.from($('ratio').options).some(o=>o.value===a.ratio))throw Error('Invalid recipe');
 for(const fields of Object.values(controls))for(const [k,v] of Object.entries(fields)){
  const [min,max]=Array.isArray(v)?v:[-v,v];
  if(!range(a[k],min,max))throw Error('Out of range adjustment');
 }
 return Object.fromEntries(Object.keys(defaults).map(k=>[k,a[k]]));
}
function recipeList(){
 $('recipes').replaceChildren();recipes.forEach((r,i)=>$('recipes').add(new Option(r.name,String(i))));
}
function loadRecipe(obj){settings=validateRecipe(obj);lut=null;commit();say('Recipe applied · Load any external LUT separately')}
function exportCube(){
 const n=17,size=n**3,data=new Uint8ClampedArray(size*4);
 for(let i=0;i<size;i++){
  for(let c=0;c<3;c++)data[i*4+c]=Math.floor(i/n**c)%n*255/(n-1);
  data[i*4+3]=255;
 }
 const grade=copy(defaults);
 for(let k of [...Object.keys(controls.Light),...Object.keys(controls.Colour),...Object.keys(controls['HSL bands']),'amount','match'])grade[k]=settings[k];
 grade['Top gradient']=0;
 let name=art.includes(settings.look)?'Original':settings.look;
 const params=looks[name].params.slice();params[8]=0;params[9]=0;
 looks.LUT={params};grade.look='LUT';
 let result;
 try{result=processFrame({data,width:size,height:1},grade,lut).data}finally{delete looks.LUT}
 let text='TITLE "smartCamera Studio"\nLUT_3D_SIZE '+n+'\n';
 for(let i=0;i<size;i++)text+=[0,1,2].map(c=>(result[i*4+c]/255).toFixed(6)).join(' ')+'\n';
 return text;
}
function initExport(){
 on('save',async()=>{
  if(recording||busy)throw Error('Finish capture first');
  const c=moving()&&!held?raster(picture,4096):compose(source(),4096,held,false);
  const b=await encodeImage(c);await deliver(b,fileName(b.type.split('/')[1]));
 });
 on('batch',async()=>{
  if(!strip.length||busy||recording)throw Error('Add photos to the strip first');
  const inputs=strip.slice(),entries=[];
  busy=true;
  try{
   for(let i=0;i<inputs.length;i++){
    say('Rendering '+(i+1)+' / '+inputs.length);await wait(20);
    const b=await encodeImage(compose(inputs[i],4096));
    entries.push(['frame-'+(i+1)+'.'+b.type.split('/')[1],b]);
   }
   await deliver(await zip(entries),fileName('zip'));
  }finally{busy=false}
 });
 files('ref',async a=>{
  const ref=await decode(a[0],320);
  const m=matchGrade(analyze(frame(raster(source(),320))),analyze(frame(ref)));
  settings.look='Original';settings.match=m;lut=null;commit();say('Reference matched · Adjust strength');
 });
 files('cube',async a=>{
  if(a[0].size>20000000)throw Error('LUT exceeds 20 MB');
  lut=parseCube(await a[0].text());$('lutName').textContent=a[0].name;sync();
 });
 on('clearGrade',()=>{lut=null;settings.match=null;$('lutName').textContent='No LUT active';commit()});
 on('lutOut',()=>deliver(new Blob([exportCube()],{type:'text/plain'}),fileName('cube')));
 on('store',()=>{
  const name=$('title').value.trim()||settings.look;
  recipes=recipes.filter(r=>r.name!==name);recipes.unshift({version:1,name,grade:copy(settings)});
  recipes=recipes.slice(0,50);write('recipes',recipes);recipeList();
 });
 on('load',()=>loadRecipe(recipes[$('recipes').selectedIndex]));
 on('remove',()=>{if(recipes.length){recipes.splice($('recipes').selectedIndex,1);write('recipes',recipes);recipeList()}});
 on('recipeOut',()=>deliver(new Blob([JSON.stringify({version:1,grade:settings})],{type:'application/json'}),fileName('json')));
 files('recipeIn',async a=>{if(a[0].size>32000)throw Error('Recipe too large');loadRecipe(JSON.parse(await a[0].text()))});
 recipeList();
}
function initGuide(){
 const guide=[
 ['Import a photo, clip or sequence. Camera requests access only when you start it. The shutter keeps a frame in this session. Export saves the displayed image.','Edit always starts from your source. Compare toggles the original. Tap the picture to position a mask. Looks and adjustments can be undone. Clearing a LUT needs a fresh import.','Camera shows available controls. Rewind keeps up to 12 small frames while active. Motion combines up to seven recent strip photos. Video records the processed preview in real time. Source clip audio is excluded.','Keep this window visible. Export before leaving. The strip drops older frames above 16 images or 27 MP.'],
 ['फ़ोटो या वीडियो खोलें। कैमरा शुरू करने पर ही अनुमति माँगी जाएगी। शटर से फ़ोटो नीचे आती है। उसे रखने के लिए निर्यात करें।','तस्वीर पर टैप करके मास्क का केंद्र चुनें। तुलना से मूल फ़ोटो देखें। संपादन से रोशनी और रंग बदलें।','कैमरा में उपलब्ध नियंत्रण देखें। Rewind पिछली 12 छोटी तस्वीरें रखता है। Motion से कई फ़ोटो मिलाएँ। वीडियो में मूल क्लिप की आवाज़ शामिल नहीं है।','ऐप बंद करने से पहले फ़ोटो निर्यात करें। 16 फ़ोटो या 27 मेगापिक्सेल के बाद पुरानी तस्वीरें हटती हैं।']
 ];
 on('help',()=>{$('instructions').replaceChildren(...guide[lang].map(text=>Object.assign(document.createElement('p'),{textContent:text})));$('guide').showModal()});
 on('lang',()=>{
  lang=1-lang;document.documentElement.lang=lang?'hi':'en';
  const t=lang?['English','गाइड','निर्यात ↓','खोलें','कैमरा','● वीडियो','तुलना','रंग','संपादन','कैमरा','मोशन','संग्रह']:['हिंदी','Guide','Export ↓','Import','Camera','● Video','Compare','Looks','Edit','Camera','Motion','Library'];
  const buttons=[$('lang'),$('help'),$('save'),$('open'),$('start'),$('record'),$('original'),...all('nav button')];
  buttons.forEach((el,i)=>el.firstChild.nodeValue=t[i]);
  translateControls();
  if(moving())$('start').textContent=lang?'बंद':'Stop';
  if(recording)$('record').textContent='■ Stop';
  refresh();
 });
}
still=sample();initUi();initTools();initDraft();initDirector();initLocal();initMotion();initCapture();initExport();initGuide();thumbnails();commit();requestAnimationFrame(tick);
