'use strict';
let scanSource,scanQuad,scanDrag=-1,scanPages=[];
function paintScan(){
 const c=$('scanView'),g=ctx(c),q=scanQuad;
 g.drawImage(scanSource,0,0,c.width,c.height);
 g.beginPath();for(const [x,y] of q)g.lineTo(x*c.width,y*c.height);g.closePath();
 g.strokeStyle=validQuad(q)?'#65ffad':'#ff6856';g.fillStyle='#67ffc925';
 g.lineWidth=3;g.fill();g.stroke();
 for(let [x,y] of q){
  g.beginPath();g.arc(x*c.width,y*c.height,12,0,2*Math.PI);g.fillStyle='#14242a';g.fill();g.stroke();
 }
}
function scanStatus(msg=''){
 $('pageCount').textContent=scanPages.length+' / 16';
 $('dropPage').disabled=$('makePDF').disabled=!scanPages.length;
 $('scanTip').textContent=msg||(lang?'कोनों को खींचकर पन्ने से मिलाएँ।':'Drag each corner to the page edge.');
}
function openScan(){
 if(busy||recording)throw Error('Finish capture first');
 scanSource=raster(source(),2200);
 if(moving())stopLive();
 const c=$('scanView'),a=raster(scanSource,840);
 c.width=a.width;c.height=a.height;scanQuad=pageEdges(frame(a));
 scanStatus();paintScan();$('scanner').showModal();
}
async function addPage(){
 if(scanPages.length>=16)throw Error('Save the current PDF before adding more pages');
 const f=rectify(frame(scanSource),scanQuad,$('paper').value);
 const jpg=await new Promise(resolve=>from(f).toBlob(resolve,'image/jpeg',.92));
 if(!jpg)throw Error('Cannot encode page');
 scanPages.push({width:f.width,height:f.height,bytes:new Uint8Array(await jpg.arrayBuffer())});
 scanStatus('Page added · Close to select another photo');
 say('Scan · '+scanPages.length+' pages ready');
}
function initTools(){
 const scan=$('scanView');
 function point(e){
  const r=scan.getBoundingClientRect();
  return [clamp((e.clientX-r.left)/r.width,0,1),clamp((e.clientY-r.top)/r.height,0,1)];
 }
 scan.onpointerdown=e=>{
  const [x,y]=point(e);scan.setPointerCapture(e.pointerId);
  const dist=scanQuad.map(([u,v])=>Math.hypot(x-u,y-v));scanDrag=dist.indexOf(Math.min(...dist));
 };
 scan.onpointermove=e=>{if(scanDrag>=0){scanQuad[scanDrag]=point(e);paintScan()}};
 scan.onpointerup=scan.onpointercancel=scan.onlostpointercapture=()=>scanDrag=-1;
 $('scanner').onclose=()=>{scanSource=null;scanDrag=-1};
 on('scan',openScan);
 on('closeScan',()=>$('scanner').close());
 on('detect',()=>{scanQuad=pageEdges(frame(raster(scanSource,840)));paintScan()});
 on('fullPage',()=>{scanQuad=[[0,0],[1,0],[1,1],[0,1]];paintScan()});
 on('addPage',async()=>{
  $('addPage').disabled=true;
  try{await addPage()}catch(e){scanStatus(e.message)}finally{$('addPage').disabled=false}
 });
 on('dropPage',()=>{scanPages.pop();scanStatus()});
 on('makePDF',async()=>{
  try{await deliver(new Blob([pdfBytes(scanPages)],{type:'application/pdf'}),fileName('pdf'));scanStatus('PDF export requested · Pages kept until cleared or closed')}
  catch(e){scanStatus(e.message)}
 });
 on('resetPages',()=>{scanPages=[];scanStatus()});
 on('panorama',async()=>{
  if(recording||busy||moving())throw Error('Stop the camera before stitching');
  busy=true;
  try{
   const count=+$('panCount').value;
   if(strip.length<count)throw Error('Import at least '+count+' overlapping frames');
   say('Matching overlap…');await wait(40);
   const inputs=strip.slice(-count).map(c=>frame(raster(c,1200)));
   const result=joinPanorama(inputs,+$('panOverlap').value);
   add(from(result));selectStill(strip.length-1);
   say('Panorama · '+result.width+' × '+result.height+' · Export to save');
  }finally{busy=false}
 });
 $('scopeType').onchange=()=>{refresh()};
}
function renderScope(f){
 const t=$('scopeType').value,c=$('scope');
 c.hidden=t!=='Waveform'&&t!=='Vectorscope';if(c.hidden)return;
 const g=ctx(c);g.putImageData(img(scopeData(f,t)),0,0);
 g.strokeStyle='#b5f7cc66';g.lineWidth=1;
 if(t==='Waveform'){
  for(let y of [5,32,64,96,123]){g.beginPath();g.moveTo(0,y);g.lineTo(256,y);g.stroke()}
 }else{
  g.beginPath();g.arc(128,64,53,0,Math.PI*2);g.stroke();
  g.beginPath();g.moveTo(128,0);g.lineTo(128,128);g.moveTo(0,64);g.lineTo(256,64);g.stroke();
 }
}
function checkpointStore(mode,operation){
 return new Promise((resolve,reject)=>{
  const req=indexedDB.open('smartCamera-local',1);
  req.onupgradeneeded=()=>req.result.createObjectStore('draft');
  req.onerror=()=>reject(Error('Local storage unavailable'));
  req.onsuccess=()=>{
   const db=req.result;
   let tx,result;
   try{tx=db.transaction('draft',mode);result=operation(tx.objectStore('draft'))}
   catch(e){if(tx)tx.abort();db.close();reject(e);return}
   tx.oncomplete=()=>{db.close();resolve(result?.result)};
   tx.onabort=()=>{db.close();reject(Error('Draft storage is full or unavailable'))};
  };
 });
}
async function clearJournal(){
 if(recording||recorder)throw Error('Finish recording first');
 await purgeJournal();
}
const clipKeys=()=>IDBKeyRange.bound('clip:','clip:~');
async function purgeJournal(){await checkpointStore('readwrite',s=>s.delete(clipKeys()))}
async function newJournal(type){
 await purgeJournal();
 let serial=0,pending=Promise.resolve(),failed=false;
 return {
  append(chunk){
   const key='clip:'+String(++serial).padStart(6,'0');
   pending=pending.then(async()=>{
    if(!failed)await checkpointStore('readwrite',s=>s.put({type,chunk},key));
   }).catch(()=>{failed=true;say('Backup storage unavailable · Export when finished')});
  },
  flush:()=>pending
 };
}
function initDraft(){
 initProjects();initEnhance();
 on('forgetClip',async()=>{await clearJournal();say('Recording backup deleted')});
 on('recoverClip',async()=>{
  if(recording||recorder)throw Error('Finish recording first');
  const chunks=await checkpointStore('readonly',s=>s.getAll(clipKeys()));
  if(!chunks.length)throw Error('No saved video chunks');
  const type=chunks[0].type;
  await deliver(new Blob(chunks.map(c=>c.chunk),{type}),fileName(type.startsWith('video/mp4')?'mp4':'webm'));
 });
 on('draftSave',async()=>{
  if(moving()||busy)throw Error('Choose a still first');
  const data=copy(settings),source=still;
  const b=await new Promise(resolve=>source.toBlob(resolve,'image/png'));
  if(!b)throw Error('Cannot encode the draft');
  await checkpointStore('readwrite',s=>s.put({image:b,recipe:{version:1,grade:data},lut},'last'));
  say('One local draft saved');
 });
 on('draftLoad',async()=>{
  if(moving()||busy)throw Error('Stop capture first');
  const d=await checkpointStore('readonly',s=>s.get('last'));
  if(!d)throw Error('No local draft');
  const c=await decode(d.image,4096);
  settings=validateRecipe(d.recipe);lut=d.lut;add(c);selectStill(strip.length-1);commit();say('Local draft restored');
 });
 on('draftClear',async()=>{await checkpointStore('readwrite',s=>s.delete('last'));say('Draft removed')});
}

function initProjects(){
 const list=$('projects'),name=$('projectName'),info=$('projectInfo');
 const report=(en,hi)=>{info.textContent=lang?hi:en};
 let pending='',until=0,locked=false;
 const title=key=>key.slice(key.indexOf('|')+1);
 function select(){
  pending='';name.value=list.value?title(list.value):'';
  for(const id of ['projectOpen','projectUpdate','projectDelete'])$(id).disabled=!list.value;
  info.textContent='';
 }
 async function reload(prefer){
  const keys=await checkpointStore('readonly',s=>s.getAllKeys(IDBKeyRange.bound('project:','project;')));
  list.replaceChildren();
  for(const key of keys.reverse()){
   const option=document.createElement('option');
   option.value=key;option.textContent=title(key);list.append(option);
  }
  list.value=keys.includes(prefer)?prefer:keys[0]||'';
  select();
 }
 list.onchange=select;
 function confirmAction(id,key){
  if(pending===id+key&&Date.now()<until){pending='';return true}
  pending=id+key;until=Date.now()+6000;
  if(id==='projectDelete')report('Tap Delete again to remove '+title(key),'हटाने के लिए फिर दबाएँ · '+title(key));
  else report('Tap Update again to replace '+title(key),'बदलने के लिए फिर दबाएँ · '+title(key));
  return false;
 }
 for(const id of ['projectOpen','projectSave','projectUpdate','projectDelete']){
  on(id,async()=>{
   if(locked)return;
   if(moving()||busy||recording){report('Choose a still first','पहले फ़ोटो चुनें');return}
   const key=list.value;
   if(id!=='projectSave'&&!key)return;
   if((id==='projectUpdate'||id==='projectDelete')&&!confirmAction(id,key))return;
   locked=true;list.disabled=true;pending='';
   try{
    if(id==='projectDelete'){
     await checkpointStore('readwrite',s=>s.delete(key));await reload();
     report('Project deleted','प्रोजेक्ट हटाया गया');return;
    }
    if(id==='projectOpen'){
     const d=await checkpointStore('readonly',s=>s.get(key));
     if(!d){await reload();return}
     const grade=validateRecipe(d.recipe),c=await decode(d.image,4096);
     if(moving()||busy||recording)throw Error('Stop capture first');
     settings=grade;lut=d.lut;historyList=[];future=[];last='';cloneFrom=null;
     $('lutName').textContent=lut?'Project LUT':'No LUT active';
     add(c);selectStill(strip.length-1);commit();name.value=title(key);
     report('Project opened','प्रोजेक्ट खुल गया');return;
    }
    const label=name.value.trim()||'Photo '+new Date().toLocaleString();
    const dest='project:'+Date.now()+'|'+label;
    const recipe={version:1,grade:copy(settings)},table=lut;
    const image=await new Promise(resolve=>still.toBlob(resolve,'image/png'));
    if(!image)throw Error('Cannot save project');
    await checkpointStore('readwrite',s=>{
     if(id==='projectUpdate')s.delete(key);
     return s.add({recipe,image,lut:table},dest);
    });
    await reload(dest);report('Project saved','प्रोजेक्ट सहेजा गया');
   }catch(e){report('Project unavailable · Check free space','प्रोजेक्ट उपलब्ध नहीं है · खाली जगह जाँचें');throw e}
   finally{locked=false;list.disabled=false}
  });
 }
 select();
 if(typeof indexedDB!=='undefined')reload().catch(()=>report('Storage unavailable','स्टोरेज उपलब्ध नहीं है'));
}
