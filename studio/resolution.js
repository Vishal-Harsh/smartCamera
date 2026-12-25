'use strict';
// Refine global translations via a local parabolic fit, then deposit aligned samples on a 2x grid.
function refineShift(anchor,candidate,d){
 const {width:w,height:h}=anchor;
 const error=(dx,dy)=>{
  const margin=Math.max(Math.abs(d.dx),Math.abs(d.dy))+2,step=Math.max(1,Math.min(w,h)/120|0);
  let sum=0,count=0;
  for(let y=margin;y<h-margin;y+=step)for(let x=margin;x<w-margin;x+=step){
   const i=4*(y*w+x);
   const diff=luma(anchor.data,i)-luma(candidate.data,i+4*(dy*w+dx));
   sum+=Math.min(diff*diff,1600);count++;
  }
  return sum/Math.max(1,count);
 };
 const x=d.dx,y=d.dy,b=error(x,y);
 function fit(a,c){
  const denom=a+c-2*b;
  return denom<.0001?0:clamp(.5*(a-c)/denom,-.5,.5);
 }
 return {x:x+fit(error(x-1,y),error(x+1,y)),y:y+fit(error(x,y-1),error(x,y+1))};
}
function drizzle(frames){
 if(frames.length<3)throw Error('Use three or more slightly shifted photos');
 const anchor=frames[0],{width:w,height:h,data:p}=anchor,W=w*2,H=h*2;
 if(w*h>1000000)throw Error('Use smaller frames');
 const accepted=[];
 for(let f of frames.slice(1)){
  const d=alignFrames(anchor,f);
  if(d.best<15)accepted.push({f,...refineShift(anchor,f,d)});
 }
 if(accepted.length<2||!accepted.some(({x,y})=>Math.max(Math.abs(x-Math.round(x)),Math.abs(y-Math.round(y)))>.12))
  throw Error('Need small subpixel shifts and a stable subject');
 const out=new Uint8ClampedArray(W*H*4);
 for(let j=0;j<H;j++)for(let i=0;i<W;i++){
  const x=i/2,y=j/2,k=4*(j*W+i),x0=x|0,y0=y|0,x1=Math.min(x0+1,w-1),y1=Math.min(y0+1,h-1);
  const a=4*(y0*w+x0),b=4*(y0*w+x1),c=4*(y1*w+x0),e=4*(y1*w+x1);
  const u=x-x0,v=y-y0;
  for(let q=0;q<3;q++)out[k+q]=(1-v)*((1-u)*p[a+q]+u*p[b+q])+v*((1-u)*p[c+q]+u*p[e+q]);
  out[k+3]=255;
  let weight=(!u&&!v)?1:.22,r=out[k]*weight,g=out[k+1]*weight,blue=out[k+2]*weight;
  for(const sample of accepted){
   const X=x+sample.x,Y=y+sample.y,xx=Math.round(X),yy=Math.round(Y);
   if(xx<0||yy<0||xx>=w||yy>=h)continue;
   const l=4*(yy*w+xx),pixels=sample.f.data;
   if(Math.abs(luma(pixels,l)-luma(out,k))>36)continue;
   const alpha=Math.max(0,1-Math.abs(X-xx)*1.95)*Math.max(0,1-Math.abs(Y-yy)*1.95);
   weight+=alpha;r+=alpha*pixels[l];g+=alpha*pixels[l+1];blue+=alpha*pixels[l+2];
  }
  out[k]=r/weight;out[k+1]=g/weight;out[k+2]=blue/weight;
 }
 return {data:out,width:W,height:H,index:0,used:1+accepted.length};
}