'use strict';
function normalized(f,m){
 const out=new Uint8ClampedArray(f.data.length);
 for(let i=0;i<out.length;i+=4){
  const v=128+42*(luma(f.data,i)-m.avg)/Math.max(8,m.std);
  out[i]=out[i+1]=out[i+2]=v;out[i+3]=255;
 }
 return {data:out,width:f.width,height:f.height};
}
// Star centroids vote for the dominant displacement. Decline ambiguous sky matches.
function brightPoints(f){
 const {width:w,height:h,data:p}=f;
 const m=analyze(f),limit=Math.max(m.avg+20,m.avg+2.5*m.std);
 const pts=[];
 for(let y=2;y<h-2;y++)for(let x=2;x<w-2;x++){
  const k=(y*w+x)*4,v=luma(p,k);
  if(v<limit)continue;
  let ok=true,base=0;
  for(let j=-1;j<=1;j++)for(let i=-1;i<=1;i++){
   let a=j*w+i;
   if(!a)continue;
   let n=luma(p,k+4*a);
   if(n>v||(n===v&&a<0))ok=false;
   base+=luma(p,k+8*a);
  }
  if(ok&&v-base/8>12)pts.push([x,y,v-base/8]);
 }
 return pts.sort((a,b)=>b[2]-a[2]).slice(0,90);
}
function matchStars(a,b){
 let best=0,pick=null;
 const votes=new Map();
 for(let p of a)for(let q of b){
  const dx=q[0]-p[0],dy=q[1]-p[1];
  if(Math.abs(dx)>64||Math.abs(dy)>64)continue;
  const key=(dx+64)*129+dy+64,n=(votes.get(key)||0)+1;
  votes.set(key,n);if(n>best){best=n;pick={dx,dy,best:0}}
 }
 return best>=Math.max(4,Math.min(a.length,b.length)*.15)?pick:null;
}
function robustStack(frames,mode){
 if(frames.length<3)throw Error('At least three frames required');
 const f=frames[0],{width:w,height:h,data:p}=f,out=p.slice(),astro=mode==='Astro';
 const points=astro?brightPoints(f):null;
 const list=[{dx:0,dy:0,p}];
 for(let next of frames.slice(1)){
  if(next.width!==w||next.height!==h)throw Error('Match image dimensions');
  const d=astro?matchStars(points,brightPoints(next)):alignFrames(f,next);
  if(d&&d.best<30)list.push({...d,p:next.data});
 }
 if(list.length<3)throw Error(astro?'Need at least four matching stars in three frames':'Not enough stable views');
 const ys=new Float32Array(list.length),rgb=new Int32Array(list.length);
 for(let y=0;y<h;y++)for(let x=0;x<w;x++){
  let n=0;
  for(const d of list){
   let X=x+d.dx,Y=y+d.dy;
   if(X<0||Y<0||X>=w||Y>=h)continue;
   const i=4*(Y*w+X),a=d.p,L=luma(a,i);
   let j=n++;
   while(j>0&&ys[j-1]>L){ys[j]=ys[j-1];rgb[j]=rgb[j-1];j--}
   ys[j]=L;rgb[j]=a[i]|a[i+1]<<8|a[i+2]<<16;
  }
  let k=4*(y*w+x);
  if(!astro){
   const take=Math.floor((n-1)*.28);
   if(n>=3&&ys[n-1]-ys[take]>10)
    for(let c=0;c<3;c++)out[k+c]=(rgb[take]>>(8*c))&255;
  }else{
   const median=ys[n>>1],cut=Math.max(8,Math.sqrt(median)*2);
   let count=0,r=0,g=0,b=0;
   for(let i=0;i<n;i++)if(Math.abs(ys[i]-median)<=cut){
    r+=rgb[i]&255;g+=(rgb[i]>>8)&255;b+=(rgb[i]>>16)&255;count++;
   }
   let gain=(1+1.35*(1-median/255)**3)/count;
   out[k]=r*gain;out[k+1]=g*gain;out[k+2]=b*gain;
  }
 }
 return {width:w,height:h,data:out,index:0,used:list.length};
}
function exposedWeight(y,base,reference,metric){
 const residual=Math.abs((y-metric.avg)/Math.max(metric.std,8)-(base-reference.avg)/Math.max(reference.std,8));
 const guard=base<12||base>243?1:1/(1+residual**4*3);
 return (.002+Math.exp(-((y-128)**2)/4600))*guard;
}
// Weighted Laplacian bands. Accumulate one input at a time to bound working memory.
function multiscaleFusion(ref,list,index){
 const {width:w,height:h,data:base}=ref;
 const levels=[];
 for(let W=w,H=h;levels.length<5&&Math.min(W,H)>=4;W=Math.ceil(W/2),H=Math.ceil(H/2)){
  levels.push({W,H,sum:new Float32Array(W*H*4)});
 }
 if(!levels.length)throw Error('Frames too small');
 function up(p,W,H,x,y,k){
  const a=(x>>1),b=y>>1,i=(b*W+a)*4+k;
  const dx=(x&1)&&a+1<W?4:0,dy=(y&1)&&b+1<H?4*W:0;
  return (p[i]+p[i+dx]+p[i+dy]+p[i+dx+dy])*.25;
 }
 const metric=analyze(ref);
 for(const d of list){
  let src=new Float32Array(w*h*4);
  for(let y=0;y<h;y++)for(let x=0;x<w;x++){
   const X=x+d.dx,Y=y+d.dy,i=(y*w+x)*4;
   const inside=X>=0&&Y>=0&&X<w&&Y<h,k=inside?(Y*w+X)*4:i;
   const p=inside?d.p:base,L=luma(p,k),r=luma(base,i);
   let weight=exposedWeight(L,r,metric,d.m);
   if(d.p===base)weight+=.025;
   else if(!inside)weight=0;
   else if(r>12&&r<243){
    // Reject inconsistent edge polarity from moving subjects.
    if(x&&X&&x+1<w&&X+1<w){
     const contrast=luma(base,i+4)-luma(base,i-4),other=luma(p,k+4)-luma(p,k-4);
     if(contrast*other < -160)weight*=.01;
    }
   }
   src[i]=p[k];src[i+1]=p[k+1];src[i+2]=p[k+2];src[i+3]=weight;
  }
  for(let l=0;l<levels.length;l++){
   const {W,H,sum}=levels[l],next=levels[l+1];
   let down=null;
   if(next){
    down=new Float32Array(next.sum.length);
    for(let y=0;y<H;y+=2)for(let x=0;x<W;x+=2){
     const dx=x+1<W?4:0,dy=y+1<H?W*4:0;
     for(let k=0;k<4;k++){
      const i=(y*W+x)*4+k;
      down[((y>>1)*next.W+(x>>1))*4+k]=.25*(src[i]+src[i+dx]+src[i+dy]+src[i+dx+dy]);
     }
    }
   }
   for(let y=0;y<H;y++)for(let x=0;x<W;x++){
    const i=(y*W+x)*4,weight=src[i+3];
    for(let k=0;k<3;k++)sum[i+k]+=weight*(src[i+k]-(next?up(down,next.W,next.H,x,y,k):0));
    sum[i+3]+=weight;
   }
   src=down;
  }
 }
 for(let l=levels.length-1;l>=0;l--){
  const {W,H,sum}=levels[l],next=levels[l+1];
  for(let y=0;y<H;y++)for(let x=0;x<W;x++){
   const i=(y*W+x)*4;
   for(let k=0;k<3;k++)sum[i+k]=sum[i+k]/Math.max(1e-8,sum[i+3])+(next?up(next.sum,next.W,next.H,x,y,k):0);
   sum[i+3]=255;
  }
 }
 return {width:w,height:h,data:new Uint8ClampedArray(levels[0].sum),used:list.length,index};
}
