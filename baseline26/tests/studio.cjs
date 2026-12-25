const fs=require('node:fs'),assert=require('node:assert/strict');
const html=fs.readFileSync('app/src/main/assets/Studio.html','utf8');
const code=html.split('<script>')[1].split('</script>')[0];
new Function(code);
const ids=[...html.matchAll(/id="([^"]+)"/g)].map(m=>m[1]);
assert.equal(ids.length,new Set(ids).size);
for(const [,id] of code.matchAll(/(?:\$|\bon|files)\('([^']+)'[),]/g))assert.ok(ids.includes(id),id);
const kernel=code.slice(0,code.indexOf('const $=id'))+code.slice(code.indexOf('function refineShift'),code.indexOf('const $=id'))+code.slice(code.indexOf('function stamp'),code.indexOf('let cloneFrom'))+code.slice(code.indexOf('function trackPoint'),code.indexOf('let trackingFrame'))+code.slice(code.indexOf('const crcTable'),code.indexOf('function validateRecipe'));
const {drizzle,stamp,trackPoint,processFrame,analyze,defaults,looks,alignFrames,fuse,parseCube,zip}=new Function(kernel+';return {drizzle,stamp,trackPoint,processFrame,analyze,defaults,looks,alignFrames,fuse,parseCube,zip}')();
function fixture(dx=0,dy=0){
 const width=120,height=96,data=new Uint8ClampedArray(width*height*4);
 for(let i=0;i<width*height;i++){
  let x=i%width-dx,y=Math.floor(i/width)-dy;
  data.set([125+89*Math.sin(x*.15)+y/4,120+86*Math.cos(.27*y),40+x+45*Math.cos(.4*y+.2*x),255],4*i);
 }
 return {width,height,data};
}
const f=fixture(),b=fixture(5,-3),out=new Map();
for(let look in looks){
 const result=processFrame(f,{...defaults,look},null,b.data);
 const s=Buffer.from(result.data).toString('base64');
 if(out.has(s))throw Error(look+' duplicates '+out.get(s));
 out.set(s,look);
 assert.deepEqual(processFrame(f,{...defaults,look,amount:0}).data,f.data,look);
}
assert.deepEqual(processFrame(f,defaults).data,f.data);
console.log(out.size,'distinct looks, identity and zero strength passed');
const lut=parseCube('LUT_3D_SIZE 2\n0 0 0\n1 0 0\n0 1 0\n1 1 0\n0 0 1\n1 0 1\n0 1 1\n1 1 1');
assert.deepEqual(processFrame(f,defaults,lut).data,f.data);
assert.throws(()=>parseCube('LUT_3D_SIZE 3\n1 2 3'));
const pt=trackPoint(f,b,.5,.5);
assert.equal(Math.round(pt.x*120),65);assert.equal(Math.round(pt.y*96),45);
const d=alignFrames(f,b);
assert.equal(d.dx,5);assert.equal(d.dy,-3);
for(const mode of ['Clean','Fusion','Erase','Ghost','Trails','Focus','Best']){
 const c=fuse([f,b,f],mode);
 assert.equal(c.data.length,f.data.length);
 assert.ok(c.data.every((v,i)=>v===[f,b,f][c.index].data[i]),mode);
}
const dr=drizzle([f,fixture(.45,-.28),fixture(-.38,.5)]);
assert.equal(dr.width,240);assert.equal(dr.height,192);
assert.throws(()=>drizzle([f,f,f]));
const spot=fixture();stamp(spot,[[.25,.25,.5,.5,.08]]);
assert.equal(spot.data[4*(48*120+60)],f.data[4*(24*120+30)]);
assert.ok(analyze(fuse([f,f],'Night')).avg>analyze(f).avg);
assert.ok(fuse([f,b],'Star trails').data.every((v,i)=>i%4===3||v===f.data[i]||v===b.data[i]));
const obj=fixture();obj.data.fill(0,8000,8200);
assert.deepEqual(fuse([f,obj,f],'Erase').data,f.data);
console.log('LUT, registration, ten stack modes and transient removal passed');
(async()=>{
 const archive=await zip([['one.txt',new Blob(['test'])],['two.txt',new Blob(['12345'])]]);
 fs.writeFileSync(process.argv[2]||'test.zip',Buffer.from(await archive.arrayBuffer()));
})();