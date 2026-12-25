'use strict';
// Ordered TL, TR, BR, BL. All coordinates normalized to the input image.
function validQuad(q){
 if(!Array.isArray(q)||q.length!==4)return false;
 for(let i=0;i<4;i++){
  const [x,y]=q[i],[u,v]=q[(i+1)%4],[a,b]=q[(i+2)%4];
  if(!Number.isFinite(x+y)||x<0||x>1||y<0||y>1||(u-x)*(b-y)-(v-y)*(a-x)<.008)return false;
 }
 return true;
}
function pageEdges(f){
 const {width:w,height:h,data:p}=f;
 const m=analyze(f);
 const threshold=clamp(m.avg+.35*m.std,105,230);
 const step=Math.max(1,Math.floor(Math.min(w,h)/300));
 const corners=[null,null,null,null],score=[-10,-10,-10,-10];
 for(let y=step;y<h-step;y+=step)for(let x=step;x<w-step;x+=step){
  const i=4*(y*w+x);
  if(luma(p,i)<threshold)continue;
  let n=0;
  for(let j=-1;j<=1;j++)for(let k=-1;k<=1;k++)if(luma(p,i+4*(j*w+k)*step)>threshold)n++;
  if(n<5)continue;
  const u=x/(w-1),v=y/(h-1);
  const values=[-u-v,u-v,u+v,v-u];
  for(let k=0;k<4;k++)if(values[k]>score[k]){score[k]=values[k];corners[k]=[u,v]}
 }
 return corners.every(Boolean)&&validQuad(corners)?corners:[[0,0],[1,0],[1,1],[0,1]];
}
function rectify(f,q,mode='Colour'){
 if(!validQuad(q))throw Error('Place corners clockwise from the upper left');
 const {width:w,height:h,data:p}=f;
 const points=q.map(([x,y])=>[x*(w-1),y*(h-1)]);
 const [[x0,y0],[x1,y1],[x2,y2],[x3,y3]]=points;
 const distance=(i,j)=>Math.hypot(points[i][0]-points[j][0],points[i][1]-points[j][1]);
 const W=Math.max(2,1+Math.round(Math.max(distance(0,1),distance(3,2))));
 const H=Math.max(2,1+Math.round(Math.max(distance(0,3),distance(1,2))));
 const ax=x1-x2,bx=x3-x2,cx=x0-x1+x2-x3,ay=y1-y2,by=y3-y2,cy=y0-y1+y2-y3;
 const det=ax*by-bx*ay;
 if(Math.abs(det)<1e-7||W*H>12000000)throw Error('Choose a smaller rectangular page');
 const g=(cx*by-bx*cy)/det,k=(ax*cy-cx*ay)/det;
 const data=new Uint8ClampedArray(W*H*4);
 for(let j=0;j<H;j++)for(let i=0;i<W;i++){
  let u=i/(W-1),v=j/(H-1),r=1+g*u+k*v;
  let x=clamp((x0+(x1-x0+g*x1)*u+(x3-x0+k*x3)*v)/r,0,w-1);
  let y=clamp((y0+(y1-y0+g*y1)*u+(y3-y0+k*y3)*v)/r,0,h-1);
  const X=Math.min(w-2,x|0),Y=Math.min(h-2,y|0),a=4*(Y*w+X),b=4*(j*W+i);
  x-=X;y-=Y;
  for(let c=0;c<3;c++)data[b+c]=(1-y)*(p[a+c]*(1-x)+p[a+c+4]*x)+y*(p[a+c+4*w]*(1-x)+p[a+c+4*w+4]*x);
  data[b+3]=255;
 }
 const result={width:W,height:H,data};
 if(mode!=='Colour'){
  const local=mode==='Ink'?blurFrame(result,Math.max(4,Math.round(Math.min(W,H)*.022))):null;
  for(let i=0;i<data.length;i+=4){
   let y=luma(data,i);
   if(local)y=y<Math.max(55,luma(local,i)*.91)?12:255;
   data[i]=data[i+1]=data[i+2]=y;
  }
 }
 return result;
}
// One JPEG stream per page with byte-accurate cross references.
function pdfBytes(pages){
 if(!pages.length)throw Error('Scan at least one page');
 let offset=0,parts=[],refs=[0];
 const enc=new TextEncoder();
 const add=s=>{const a=typeof s==='string'?enc.encode(s):s;parts.push(a);offset+=a.length};
 const obj=(i,s)=>{refs[i]=offset;add(i+' 0 obj\n'+s+'\nendobj\n')};
 add('%PDF-1.4\n');
 obj(1,'<< /Type /Catalog /Pages 2 0 R >>');
 obj(2,'<< /Type /Pages /Count '+pages.length+' /Kids ['+pages.map((_,i)=>(3+i*3)+' 0 R').join(' ')+'] >>');
 pages.forEach(({width:w,height:h,bytes},i)=>{
  const id=3+i*3,scale=Math.min(563/w,810/h),W=(w*scale).toFixed(2),H=(h*scale).toFixed(2);
  obj(id,'<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /XObject << /Pic '+(id+2)+' 0 R >> >> /Contents '+(id+1)+' 0 R >>');
  const draw='q '+W+' 0 0 '+H+' '+((595-W)/2).toFixed(2)+' '+((842-H)/2).toFixed(2)+' cm /Pic Do Q\n';
  obj(id+1,'<< /Length '+draw.length+' >>\nstream\n'+draw+'endstream');
  refs[id+2]=offset;add((id+2)+' 0 obj\n<< /Type /XObject /Subtype /Image /Width '+w+' /Height '+h+' /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length '+bytes.length+' >>\nstream\n');
  add(bytes);add('\nendstream\nendobj\n');
 });
 const start=offset;
 add('xref\n0 '+refs.length+'\n0000000000 65535 f \n');
 for(const pos of refs.slice(1))add(String(pos).padStart(10,'0')+' 00000 n \n');
 add('trailer\n<< /Size '+refs.length+' /Root 1 0 R >>\nstartxref\n'+start+'\n%%EOF\n');
 const out=new Uint8Array(offset);let j=0;
 for(const part of parts){out.set(part,j);j+=part.length}
 return out;
}
function panOffset(a,b,manual=0){
 const {width:w,height:h,data:p}=a;
 if(b.width!==w||b.height!==h||w<40||h<40)throw Error('Use matching photo dimensions');
 if(manual)return [Math.round(w*(1-manual/100)),0];
 let best=-2,X=0,Y=0;
 function check(x,y){
  if(x<.14*w||x>.84*w||Math.abs(y)>.2*h)return;
  const sx=Math.max(1,(w-x)/30|0),sy=Math.max(1,h/32|0);
  let n=0,A=0,B=0,AA=0,BB=0,AB=0;
  for(let v=Math.max(0,y);v<Math.min(h,h+y);v+=sy)for(let u=x;u<w;u+=sx){
   const l=luma(p,(v*w+u)*4),r=luma(b.data,((v-y)*w+u-x)*4);
   A+=l;B+=r;AA+=l*l;BB+=r*r;AB+=l*r;n++;
  }
  const varA=AA-A*A/n,varB=BB-B*B/n;
  if(Math.min(varA,varB)<20*n)return;
  const score=(AB-A*B/n)/Math.sqrt(varA*varB)-.04*Math.abs(y)/h;
  if(score>best){best=score;X=x;Y=y}
 }
 const d=Math.max(1,Math.floor(Math.min(w,h)/95));
 for(let y=-d*Math.floor(.18*h/d);y<=.18*h;y+=d)for(let x=Math.ceil(.15*w);x<.84*w;x+=d)check(x,y);
 const x0=X,y0=Y;
 for(let y=y0-d;y<=y0+d;y++)for(let x=x0-d;x<=x0+d;x++)check(x,y);
 if(best<.65)throw Error('Overlap uncertain. Pick a manual overlap or use a steadier sequence.');
 return [X,Y];
}
function joinPanorama(frames,manual=0){
 if(frames.length<2)throw Error('Import at least two images, left to right');
 const {width:w,height:h}=frames[0],pos=[[0,0]];
 for(let i=1;i<frames.length;i++){
  const [u,v]=panOffset(frames[i-1],frames[i],manual);
  pos.push([pos[i-1][0]+u,pos[i-1][1]+v]);
 }
 const top=Math.max(...pos.map(a=>a[1])),H=h+Math.min(...pos.map(a=>a[1]))-top;
 const W=w+pos[pos.length-1][0];
 if(H<h*.55||W*H>10000000)throw Error('Too much drift or too many images');
 let data=new Uint8ClampedArray(W*H*4);
 frames.forEach(({data:p},i)=>{
  let [x0,y0]=pos[i],overlap=i?w+pos[i-1][0]-x0:0;
  for(let y=0;y<H;y++)for(let x=0;x<w;x++){
   let src=4*((y+top-y0)*w+x),dst=4*(y*W+x+x0);
   const t=overlap?clamp((x/overlap-.32)/.36,0,1):1;
   for(let c=0;c<3;c++)data[dst+c]+=(p[src+c]-data[dst+c])*t;
   data[dst+3]=255;
  }
 });
 return {width:W,height:H,data};
}
function scopeData(f,type){
 const w=256,h=128,data=new Uint8ClampedArray(w*h*4),p=f.data;
 for(let i=0;i<data.length;i+=4){data[i+3]=255;data[i+2]=10}
 for(let y=0;y<f.height;y++)for(let x=0;x<f.width;x++){
  const i=4*(y*f.width+x),L=luma(p,i);
  let u=type==='Waveform'?x*w/f.width:128+.55*(p[i+2]-L);
  let v=type==='Waveform'?127-L/2:64-.32*(p[i]-L);
  const j=4*((clamp(v,0,h-1)|0)*w+(clamp(u,0,w-1)|0));
  for(let c=0;c<3;c++)data[j+c]+=28+p[i+c]*.28;
 }
 return {width:w,height:h,data};
}
function falseColour(f){
 const p=f.data.slice(),stops=[[110,40,196],[35,83,222],[28,177,192],[68,182,106],[155,155,155],[249,164,68],[249,39,51]];
 for(let i=0;i<p.length;i+=4){
  const L=luma(p,i),c=stops[L<8?0:L<40?1:L<85?2:L<125?3:L<177?4:L<240?5:6];
  p[i]=c[0];p[i+1]=c[1];p[i+2]=c[2];
 }
 return {...f,width:f.width,height:f.height,data:p};
}