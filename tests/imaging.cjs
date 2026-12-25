const fs=require('node:fs'),assert=require('node:assert/strict');
const source=['engine','stack','fusion','imaging'].map(name=>fs.readFileSync('studio/'+name+'.js','utf8')).join('\n');
const {rectify,pageEdges,pdfBytes,scopeData,falseColour,joinPanorama,matchStars,brightPoints,fuse,validQuad}=new Function(source+';return {rectify,pageEdges,pdfBytes,scopeData,falseColour,joinPanorama,matchStars,brightPoints,fuse,validQuad}')();
function generate(w,h,fn){
 const data=new Uint8ClampedArray(w*h*4);
 for(let y=0;y<h;y++)for(let x=0;x<w;x++){
  let c=fn(x,y);data.set([c,c,c,255],(y*w+x)*4);
 }
 return {data,width:w,height:h};
}
let page=generate(180,140,(x,y)=>x>=20&&x<=155&&y>=16&&y<=122?235:19);
let quad=pageEdges(page);
assert.ok(validQuad(quad));assert.ok(!validQuad(quad.slice().reverse()));
let out=rectify(page,quad,'Ink');
assert.ok(Math.abs(out.width-136)<4&&Math.abs(out.height-107)<4);
assert.ok(out.data[4*1000]>240);
assert.ok(rectify(page,[[.2,.1],[.8,.16],[.9,.93],[.08,.95]],'Grey').height>95);
assert.deepEqual(rectify(page,[[0,0],[1,0],[1,1],[0,1]]).data,page.data);
for(const type of ['Waveform','Vectorscope'])assert.equal(scopeData(page,type).data.length,256*128*4);
assert.ok(falseColour(page).data[2]>falseColour(page).data[0]);
const scene=(x,y)=>125+42*Math.sin(x*.137+y*.07)+31*Math.cos(y*.23-x*.13)+40*Math.sin((x+30)*y*.00082);
const a=generate(240,168,scene),b=generate(240,168,(x,y)=>scene(x+144,y+8));
const wide=joinPanorama([a,b]);
assert.equal(wide.width,384);assert.equal(wide.height,160);
assert.ok(wide.data.every((v,i)=>v===generateWide(i)));
function generateWide(i){if(i%4===3)return 255;return Math.round(scene((i>>2)%384,8+Math.floor(i/1536)))}
const stars=[[18,20],[34,63],[77,16],[86,43],[18,35],[108,33],[13,76]];
const sky=(dx,dy)=>generate(128,96,(x,y)=>stars.some(([u,v])=>u+dx===x&&v+dy===y)?205:8);
const skies=[sky(0,0),sky(4,-2),sky(-3,1)];
const shift=matchStars(brightPoints(skies[0]),brightPoints(skies[1]));
assert.equal(shift.dx,4);assert.equal(shift.dy,-2);
const stack=fuse(skies,'Astro');assert.ok(stack.data[(20*128+18)*4]>=205&&stack.data[0]<30);
const glare=generate(240,168,(x,y)=>x>110&&x<120?255:scene(x,y));
const suppressed=fuse([glare,a,a],'Glass');
assert.equal(suppressed.data[4*115],a.data[4*115]);
const bracket=[.55,1,1.7].map(k=>generate(240,168,(x,y)=>k*scene(x,y)));
const hdr=fuse(bracket,'Fusion');assert.equal(hdr.used,3);
const jpg=process.argv[2]?fs.readFileSync(process.argv[2]):Uint8Array.of(255,216,255,217);
const pdf=pdfBytes([1,2].map(()=>({bytes:jpg,width:160,height:120})));
const text=Buffer.from(pdf).toString('latin1');
const start=Number(text.match(/startxref\n(\d+)/)[1]);
assert.ok(text.slice(start).startsWith('xref\n0 9\n'));
const refs=text.slice(start).split('\n').slice(3,11);
refs.forEach((s,i)=>assert.ok(text.slice(+s.split(' ')[0]).startsWith((i+1)+' 0 obj')));
if(process.argv[3])fs.writeFileSync(process.argv[3],pdf);
console.log('Page geometry, PDF offsets, scopes, panorama pixels, star alignment, glare removal and exposure stacks passed');
