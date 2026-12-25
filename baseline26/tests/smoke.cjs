// Small deterministic DOM and canvas substitutes exercise wiring. No browser or device emulation.
const fs=require('node:fs'),assert=require('node:assert/strict');
const html=fs.readFileSync('app/src/main/assets/Studio.html','utf8');
const script=html.split('<script>')[1].split('</script>')[0];
class Element {
 constructor(tag){
  this.tag=tag;this.children=[];this.style={};this.dataset={};this.value='';this.classList={toggle(){},add(){},remove(){}};
  this.width=50;this.height=30;this.firstChild={};this.options=[];this.selectedIndex=0;
 }
 append(...nodes){
  nodes.forEach((el,i)=>{if(typeof el==='object')el.nextElementSibling=nodes[i+1]});
  this.children.push(...nodes);
 }
 replaceChildren(...nodes){this.children=[];this.append(...nodes)}
 add(o){this.options.push(o)}
 setAttribute(){}
 getBoundingClientRect(){return {width:750,height:420,left:0,top:0}}
 getContext(){
  return {fillRect(){},beginPath(){},arc(){},lineTo(){},moveTo(){},fill(){},createLinearGradient(){return {addColorStop(){}}},
   translate(){},rotate(){},scale(){},drawImage(){},putImageData(){},clearRect(){},stroke(){},restore(){},save(){},
   getImageData(x,y,w,h){return {data:new Uint8ClampedArray(w*h*4),width:w,height:h}}};
 }
}
const nodes={};
for(const [,tag,id] of html.matchAll(/<(\w+)[^>]*\bid="([^"]+)"/g))nodes[id]=new Element(tag);
const tabs=[...html.matchAll(/data-tab="([^"]+)"/g)].map(m=>{let b=new Element('button');b.dataset.tab=m[1];return b});
nodes.ratio.options=[{value:'Source'}];nodes.category.value='All looks';nodes.merge.value='Clean';
const document={getElementById:id=>{assert.ok(nodes[id],id);return nodes[id]},createElement:t=>new Element(t),
 querySelectorAll:q=>q==='nav button'?tabs:q==='#presets button'?nodes.presets.children:[],
 addEventListener(){},documentElement:{}};
const window={addEventListener(){}};
class ResizeObserver {observe(){}}
class ImageData {constructor(data,width,height){Object.assign(this,{data,width,height})}}
const fn=new Function('window','document','ResizeObserver','ImageData','requestAnimationFrame','localStorage','Option',script+
 ';return {render,settings:()=>settings,parseCube,exportCube,loadRecipe,defaults,tick,resetPreview,bindTestStream:()=>{stream={};pending=0}}');
let animationRequests=0;
const app=fn(window,document,ResizeObserver,ImageData,()=>++animationRequests,{getItem(){return null},setItem(){}},class {});
(async()=>{
 assert.equal(nodes.presets.children.length,10);
 app.render();
 nodes.presets.children[3].onclick();
 assert.equal(app.settings().look,'Amber Horizon');
 await nodes.undo.onclick();assert.equal(app.settings().look,'Original');
 await nodes.redo.onclick();assert.equal(app.settings().look,'Amber Horizon');
 const amberThumbnail=nodes.presets.children[3].children[0];
 await nodes.favourite.onclick();
 nodes.category.value='Favourites';nodes.category.onchange();
 assert.equal(nodes.presets.children.length,1);
 assert.equal(nodes.presets.children[0].children[0],amberThumbnail);
 nodes.category.value='All looks';nodes.category.onchange();
 assert.equal(nodes.presets.children.length,10);
 assert.equal(nodes.presets.children[3].children[0],amberThumbnail);
 tabs[1].onclick();assert.equal(nodes.edit.hidden,false);
 await nodes.rotate.onclick();assert.equal(app.settings().angle,90);
 await nodes.reset.onclick();assert.deepEqual(app.settings(),app.defaults);
 const cube=app.parseCube(app.exportCube());assert.equal(cube.n,17);
 assert.throws(()=>app.loadRecipe({version:1,grade:{...app.defaults,stamps:[[0,1,1,0,500]]}}));
 app.loadRecipe({version:1,grade:{...app.defaults,Exposure:1}});
 assert.equal(app.settings().Exposure,1);
 app.loadRecipe({version:1,grade:{...app.defaults,look:'Summer Archive'}});
 assert.equal(app.settings().look,'Summer Archive');
 for(let i=0;i<50;i++){
  await nodes.random.onclick();
  assert.ok(nodes.presets.children.some(button=>button.dataset.name===app.settings().look));
 }
 await nodes.lang.onclick();assert.equal(document.documentElement.lang,'hi');
 let videoFrame,videoRequests=0,cancelled=0;
 nodes.video.requestVideoFrameCallback=callback=>{videoFrame=callback;return ++videoRequests};
 nodes.video.cancelVideoFrameCallback=id=>{cancelled=id};
 app.bindTestStream();
 const before=animationRequests;
 app.tick(100);app.tick(140);
 assert.equal(videoRequests,1);
 assert.equal(animationRequests-before,2,'only reschedule the loop until a new video frame arrives');
 videoFrame();
 app.tick(180);
 assert.equal(animationRequests-before,4,'schedule one render for the new video frame');
 app.resetPreview();
 assert.equal(cancelled,2,'stop polling video after leaving live preview');
 console.log('Mock UI startup, rendering calls, 10 tiles, undo/redo, rotate/reset, LUT round trip, recipe validation and language switch passed');
})();
