'use strict';
function alignFrames(a,b){
 const {width:w,height:h}=a;
 if(w!==b.width||h!==b.height)throw Error('Frames need matching dimensions');
 const A=a.data,B=b.data;
 const margin=Math.min(48,Math.floor(Math.min(w,h)*.08)),step=Math.max(2,Math.floor(Math.min(w,h)/55));
 let dx=0,dy=0,best=Infinity;
 for(let scale of [4,1]){
  const range=scale===4?margin-margin%4:4, x0=dx,y0=dy;
  for(let y=y0-range;y<=y0+range;y+=scale)for(let x=x0-range;x<=x0+range;x+=scale){
   if(Math.abs(x)>margin||Math.abs(y)>margin)continue;
   let error=0,n=0;
   for(let j=margin;j<h-margin;j+=step)for(let i=margin;i<w-margin;i+=step){
    let k=4*(j*w+i);
    error+=Math.min(55,Math.abs(luma(A,k)-luma(B,k+4*(y*w+x))));n++;
   }
   let loss=error/n+.012*(Math.abs(x)+Math.abs(y));
   if(loss<best){dx=x;dy=y;best=loss}
  }
 }
 return {dx,dy,best};
}
function fuse(frames,mode){
 if(frames.length<2)throw Error('Choose two or more frames');
 if(mode==='Glass'||mode==='Astro')return robustStack(frames,mode);
 const metrics=frames.map(analyze);
 const quality=m=>m.detail*(1-.7*(m.high+m.low))-4*(m.high+m.low);
 let index=0;
 metrics.forEach((m,i)=>{if(quality(m)>quality(metrics[index]))index=i});
 if(mode==='Best')return {...frames[index],index};
 if(mode==='Ghost'||mode==='Trails'||mode==='Erase')index=0;
 const f=frames[index],w=f.width,h=f.height,out=f.data.slice();
 const fixed=mode==='Star trails',night=mode==='Night';
 if(fixed)mode='Trails';if(night)mode='Clean';
 if(frames.some(b=>b.width!==w||b.height!==h))throw Error('Frames need matching dimensions');
 const adj=mode==='Fusion'?normalized(f,metrics[index]):null;
 const offsets=frames.map((b,i)=>fixed||i===index?{dx:0,dy:0,best:0}:adj?alignFrames(adj,normalized(b,metrics[i])):alignFrames(f,b));
 const list=offsets.map((d,i)=>({...d,p:frames[i].data,m:metrics[i]})).filter(d=>d.best<(mode==='Fusion'?32:36));
 if(list.length<2)throw Error('No reliable alignment. Use a steadier sequence.');
 if(mode==='Fusion')return multiscaleFusion(f,list,index);
 const samples=new Uint8Array(list.length);
 for(let y=0;y<h;y++)for(let x=0;x<w;x++){
  const i=4*(y*w+x);
  let r=0,g=0,b=0,total=0,peak=-1;
  for(const d of list){
   const X=x+d.dx,Y=y+d.dy;
   if(X<0||Y<0||X>=w||Y>=h)continue;
   const k=4*(Y*w+X),p=d.p,L=luma(p,k);
   if(mode==='Erase')continue;
   if(mode==='Clean'&&Math.max(Math.abs(p[k]-f.data[i]),Math.abs(p[k+1]-f.data[i+1]),Math.abs(p[k+2]-f.data[i+2]))>26)continue;
   let weight=1;

   if(mode==='Trails'||mode==='Focus'){
    const score=mode==='Trails'?L:Math.abs(4*L-luma(p,X?k-4:k)-luma(p,X<w-1?k+4:k)-luma(p,Y?k-w*4:k)-luma(p,Y<h-1?k+w*4:k));
    if(score<=peak)continue;
    peak=score;r=g=b=total=0;
   }
   r+=weight*p[k];g+=weight*p[k+1];b+=weight*p[k+2];total+=weight;
  }
  if(mode==='Erase'){
   for(let c=0;c<3;c++){
    let n=0;
    for(const d of list){
     const X=x+d.dx,Y=y+d.dy;
     if(X>=0&&X<w&&Y>=0&&Y<h)samples[n++]=d.p[4*(Y*w+X)+c];
    }
    out[i+c]=samples.subarray(0,n).sort()[n>>1];
   }
  }else if(total){out[i]=r/total;out[i+1]=g/total;out[i+2]=b/total}
 }
 if(night)for(let i=0;i<out.length;i+=4){
  const gain=1+1.25*(1-luma(out,i)/255)**2;
  for(let c=0;c<3;c++)out[i+c]*=gain;
 }
 return {width:w,height:h,data:out,index,used:list.length};
}
function director(m,motion=0){
 if(motion>22)return ['Motion detected · Brace the camera','हलचल है · कैमरा स्थिर रखें'];
 if(m.high>.1)return ['Highlights clipping · Lower exposure','तेज़ रोशनी है · एक्सपोज़र घटाएँ'];
 if(m.low>.24||m.avg<52)return ['Dark scene · Try Clean on a steady surface','कम रोशनी है · कैमरा टिकाकर Clean आज़माएँ'];
 if(m.detail<2)return ['Low detail · Check focus or move closer','फ़ोकस जाँचें या पास जाएँ'];
 if(m.std<34)return ['Flat light · Add contrast','कंट्रास्ट बढ़ाएँ'];
 return ['Balanced light · Check your framing','रोशनी संतुलित है · फ़्रेम जाँचें'];
}