'use strict';
// Independent pixel engine. Render from the original every time.
const clamp=(v,lo=0,hi=255)=>Math.min(hi,Math.max(lo,v));
const luma=(p,i)=>(54*p[i]+183*p[i+1]+19*p[i+2])/256;
const looks={};
// Contrast, saturation, lift, tint (RGB), shadow warmth, highlights, grain, vignette.
function collection(group,rows){
 for(const row of rows.trim().split('\n')){
  const [name,params]=row.split('|');
  looks[name]={group,params:params.split(' ').map(Number)};
 }
}
collection('Cinema',`Original|100 100 0 0 0 0 0 0 0 0
Midnight Harbour|119 78 -12 -6 5 14 -20 8 3 28
Amber Horizon|107 116 6 12 2 -13 -7 22 2 14
Summer Archive|92 110 12 9 4 -9 12 4 10 12
Faded Sunday|78 71 12 6 2 1 9 2 7 17
Electric Monsoon|126 147 -5 -12 6 13 -12 20 0 24
Violet Circuit|121 135 -5 10 -8 18 -21 13 0 18
Cloud Silk|81 81 22 1 4 8 -6 6 0 0
Rose Mist|86 88 16 14 -4 5 8 16 0 7
Courtyard|112 89 4 2 3 -5 -12 19 8 23
Saffron Rail|115 125 2 9 1 -16 -9 30 5 18
City Rain|105 62 -6 -6 2 9 -17 2 6 22
Cinema Jade|111 110 0 -9 6 2 -16 17 3 9
Blue Hour|99 95 -10 -12 -3 17 -18 3 2 12
Studio Skin|96 95 8 5 1 -3 0 8 0 4
Winter Sun|116 80 5 3 2 6 -25 28 1 10
Petrol|128 102 -14 -13 4 10 -10 15 4 26
Temple Gold|108 126 -1 8 4 -13 13 24 7 19
Velvet|90 85 -5 10 -4 1 18 0 6 26
Night Taxi|140 120 -11 4 1 -5 -22 31 4 35
Crystal|113 112 4 0 1 3 -4 2 0 0
Forest Walk|103 115 -6 -4 9 -3 -6 16 3 18
Apricot|91 112 11 14 0 -8 7 16 1 3
Copper Coast|117 99 -4 6 1 -2 -28 34 0 20`);
collection('Film',`Memory Mode|83 72 14 9 3 -2 8 15 15 26
Letterpress|145 0 -1 0 0 0 0 0 9 17
Graphite|108 0 -6 0 0 0 0 0 3 9
Silver Rain|113 0 4 -4 0 7 -5 2 12 13
Sepia Ink|104 0 3 19 5 -15 10 11 13 18
Salt Print|76 0 18 4 2 -3 5 2 18 13
Charcoal|164 0 -21 0 0 0 0 0 14 32
Infra Blue|126 0 -4 -12 2 19 -17 0 7 15
Newsprint|132 15 9 1 1 -3 5 1 22 3
Warm Silver|116 0 4 6 3 0 -3 10 2 24
Biscuit|96 54 13 10 4 -10 11 12 8 15
Old Port|116 53 -3 9 2 -5 2 14 13 31
Analog Green|89 87 8 -3 9 -1 -5 12 17 16
Instant Flash|123 88 16 5 3 -4 9 1 14 34
Slide 64|126 133 -2 1 0 3 -8 4 5 13
Red Room|114 18 -9 38 -10 -18 28 24 10 29`);
const art=['Liquid Space','Fractured Glass','Ember Drift','Solar Dust','Halo Portrait','Shadow Bloom','Temporal Echo','Frozen World','Time Fracture','Gravity Error','Parallel Self','Midnight Sun','Colour Prison','Temporal Glass','Shadow Twin','Electric Soul','Liquid Reality','Frozen Universe','Dream Walker','Paper World','Neon Edge','Colour Hunter','Solar Print','Mirror Lake','Signal Split','Pop Blocks','Prism','Blueprint','Negative','Heat Map','Tunnel','Dot Screen'];
for(const name of art)looks[name]={group:'Experimental',params:looks.Original.params};
const controls={
 Light:{Exposure:[-3,3,.1],Contrast:100,Shadows:100,Highlights:100,Whites:80,Blacks:80,'Mid curve':70,'Top gradient':100},
 Colour:{Temperature:100,Tint:100,Saturation:100,Vibrance:100,Hue:180,'Red curve':64,'Green curve':64,'Blue curve':64,'Skin warmth':60},
 'HSL bands':{'Red saturation':100,'Green saturation':100,'Blue saturation':100,'Red light':80,'Green light':80,'Blue light':80},
 Detail:{Sharpen:[0,100],Denoise:[0,100],Grain:[0,70],Vignette:[0,100],Bloom:[0,100],Halation:[0,100]},
 Portrait:{'Blur outside':[0,100],'Light subject':100,'Radius':[8,90,1,35],'Feather':[1,50,1,20]},
 Optics:{'Red fringe':[-100,100],'Blue fringe':[-100,100],'Corner gain':[0,100]},
 Geometry:{Straighten:[-30,30,.5],Perspective:[-40,40],Distortion:[-40,40],Zoom:[100,300,1,100]}
};
const defaults={look:'Original',stamps:[],layers:[],amount:100,cx:.5,cy:.5,angle:0,flip:false,ratio:'Source',match:null};
for(const group of Object.values(controls))for(const [k,v] of Object.entries(group))defaults[k]=v[3]||0;
function analyze(f){
 const p=f.data,hist=new Uint32Array(64),rgb=new Uint32Array(192),sum=[0,0,0];
 let n=0,avg=0,sq=0,high=0,low=0,edge=0;
 for(let j=0;j<f.height;j+=Math.max(1,f.height/160|0))for(let x=0;x<f.width;x+=Math.max(1,f.width/200|0)){
  let i=4*(j*f.width+x),y=luma(p,i);
  hist[y>>2]++;avg+=y;sq+=y*y;n++;if(y>=248)high++;if(y<9)low++;
  if(x>0)edge+=Math.abs(y-luma(p,i-4));
  for(let k=0;k<3;k++){sum[k]+=p[i+k];rgb[k*64+(p[i+k]>>2)]++}
 }
 avg/=n;
 return {avg,std:Math.sqrt(Math.max(0,sq/n-avg*avg)),cast:sum.map(v=>v/n-avg),hist,rgb,low:low/n,high:high/n,detail:edge/n};
}
function matchGrade(a,b){
 return [clamp((b.std+15)/(a.std+15),.7,1.35),a.avg,clamp(b.avg-a.avg,-45,45),...b.cast.map((v,i)=>clamp(v-a.cast[i],-45,45))];
}
function parseCube(text){
 let n=0,v=[];
 for(let row of text.split(/\r?\n/)){
  row=row.split('#')[0].trim();
  if(!row||row.startsWith('TITLE'))continue;
  if(row.startsWith('LUT_3D_SIZE ')){n=Number(row.split(/\s+/)[1]);continue}
  if(/^DOMAIN_(MIN|MAX)/.test(row)){
   if(row.split(/\s+/).slice(1).every(x=>+x===(row.startsWith('DOMAIN_MIN')?0:1)))continue;
   throw Error('Use a unit-domain LUT');
  }
  const p=row.split(/\s+/).map(Number);
  if(p.length!==3||!p.every(Number.isFinite))throw Error('Invalid LUT row');
  v.push(...p);
 }
 if(!Number.isInteger(n)||n<2||n>65||v.length!==3*n**3)throw Error('Expected a 2–65 point 3D .cube file');
 return {n,v:Float32Array.from(v)};
}
function applyCube(lut,r,g,b,out){
 const {n,v}=lut,s=(n-1)/255;
 r=clamp(r)*s;g=clamp(g)*s;b=clamp(b)*s;
 let x=Math.min(r|0,n-2),y=Math.min(g|0,n-2),z=Math.min(b|0,n-2);
 let t=3*(x+n*y+n*n*z);
 r-=x;g-=y;b-=z;
 out.fill(0);
 for(let k=0;k<8;k++){
  let i=t+3*((k&1)+n*((k>>1)&1)+n*n*(k>>2));
  let w=255*(k&1?r:1-r)*(k&2?g:1-g)*(k&4?b:1-b);
  for(let j=0;j<3;j++)out[j]+=w*v[i+j];
 }
}
function blurFrame(f,radius){
 const {width:w,height:h,data:p}=f,tmp=new Uint8ClampedArray(p.length),out=new Uint8ClampedArray(p.length);
 const pass=(a,b,width,height,stride,row)=>{
  for(let j=0;j<height;j++)for(let c=0;c<3;c++){
   let i=j*row+c,sum=0;
   for(let x=-radius;x<=radius;x++)sum+=a[i+clamp(x,0,width-1)*stride];
   for(let x=0;x<width;x++){
    b[i+x*stride]=sum/(radius*2+1);
    sum+=a[i+clamp(x+radius+1,0,width-1)*stride]-a[i+clamp(x-radius,0,width-1)*stride];
   }
  }
 };
 pass(p,tmp,w,h,4,w*4);pass(tmp,out,h,w,4*w,4);return out;
}
function processFrame(f,s,lut=null,previous=null,buffer=null){
 const {width:w,height:h,data:p}=f;
 const out=buffer?.length===p.length?buffer:new Uint8ClampedArray(p.length);
 const [co,sa,lift,red,green,blue,cold,warm,noise,shade]=looks[s.look].params;
 const t=s.amount/100,artId=art.indexOf(s.look),soft=s.Bloom||s.Halation||s['Blur outside']||[4,5,18].includes(artId);
 const blur=soft?blurFrame(f,Math.max(2,Math.round(Math.min(w,h)*.016))):null;
 const q=previous?.length===p.length?previous:p;
 const channel=(x,y,c)=>{
  x=clamp(x,0,w-1);y=clamp(y,0,h-1);
  const i=4*((y|0)*w+(x|0))+c,a=x%1,b=y%1,D=(x|0)<w-1?4:0,E=(y|0)<h-1?w*4:0;
  return (1-b)*((1-a)*p[i]+a*p[i+D])+b*((1-a)*p[i+E]+a*p[i+E+D]);
 };
 const gain=2**s.Exposure,cs=Math.cos(s.Hue*Math.PI/180),sn=Math.sin(s.Hue*Math.PI/180);
 const get=(x,y)=>4*(clamp(y|0,0,h-1)*w+clamp(x|0,0,w-1));
 const rgb=[0,0,0],W=Math.min(w,h);
 const needsRadius=s['Light subject']||s['Blur outside']||artId===4;
 const grain=noise*t+s.Grain;
 const needsRandom=grain||artId===2||artId===3||artId===17;
 const hasBands=s['Red saturation']||s['Green saturation']||s['Blue saturation']||s['Red light']||s['Green light']||s['Blue light'];
 let seed=193;
 for(let j=0;j<h;j++)for(let x=0;x<w;x++){
  const i=(j*w+x)*4,u=x/w,v=j/h,dx=u-s.cx,dy=v-s.cy,d=dx*dx+dy*dy;
  let k=i,r=p[i],g=p[i+1],b=p[i+2];
  if(artId>=0||s.Perspective||s.Distortion){
   let scale=1+s.Distortion/50*d+s.Perspective/100*(v-.5);
   let X=x+dx*w*(scale-1),Y=j+dy*h*(scale-1);
   switch(artId){
    case 0:X+=.044*w*Math.sin(v*20+u*4);Y+=.02*h*Math.cos(u*23);break;
    case 1:X+=.045*w*Math.sin((u*7|0)*17+(v*10|0));Y+=.04*h*Math.sin((v*10|0)*18);break;
    case 8:X+=w*.04*Math.cos((v*15|0)*17);break;
    case 9:Y=((j+h*(1+.22*Math.sin(5*u)))%h);break;
    case 10:X=w*Math.min(u,1-u)*2;break;
    case 13:X+=w*.013*Math.sin(u*145);break;
    case 16:X+=w*.025*Math.sin(42*v+20*u);break;
    case 23:if(v>.55){Y=(1.1-v)*h;X+=w*.013*Math.sin(v*180)}break;
    case 25:{const z=Math.max(2,W/65|0);X=x-x%z;Y=j-j%z;break}
    case 30:X+=dx*w*(d-.35);Y+=dy*h*(d-.35);break;
   }
   k=get(X,Y);r=p[k];g=p[k+1];b=p[k+2];
  }
  const y=luma(p,k),m=y/255;
  const radial=needsRadius?clamp((Math.sqrt((dx*w)**2+(dy*h)**2)/W-s.Radius/100)/(s.Feather/100),0,1):0;
  const dot=needsRandom?((seed=Math.imul(seed,1664525)+1013904223|0)>>>0)/4294967296:0;
  if(artId>=0){
   let e=Math.abs(y-luma(p,get(x+1,j)))+Math.abs(y-luma(p,get(x,j+1)));
   switch(artId){
    case 2:r+=35;g*=.83;b*=.6;if(dot>.994){r=255;g=170;b=20}break;
    case 3:r+=25;g+=13;b-=14;if(dot>.982)r=g=b=255;break;
    case 4:case 5:case 18:{
     let a=artId===4?radial*.78:artId===5?(1-m)*.8:.65;
     r+=(blur[k]-r)*a+24*a;g+=(blur[k+1]-g)*a+10*a;b+=(blur[k+2]-b)*a+(artId===18?44:6)*a;break}
    case 6:{const n=get(x-w*.04,j);r=(r+q[n])*.55;g=(g+q[n+1])*.5;b=(b+q[n+2])*.54;break}
    case 7:r=y*.68;g=y+7;b=y*1.1+28;break;
    case 8:case 13:if((artId===8?v*15:u*24)&1){r=q[k];g=q[k+1];b=q[k+2]}break;
    case 11:r=255-Math.abs(2*y-255);g=y*.62;b=160-y*.45;break;
    case 12:if(r<g*1.23||r<b*1.23)r=g=b=y;break;
    case 14:{let a=1-.65*(1-luma(p,get(w-x,j))/255);r*=a;g*=a;b*=a;break}
    case 15:r=y*.4+e*3;g=y*.25+e*6;b=60+e*10;break;
    case 17:r=y*.7;g=y*.92;b=y*1.2+14;if(dot>.987)r=g=b=255;break;
    case 19:r=Math.round(r/48)*48-e;g=Math.round(g/48)*48-e;b=Math.round(b/48)*48-e;break;
    case 20:r=e*7;g=e*3;b=e*9+12;break;
    case 21:{const a=get(w*s.cx,h*s.cy);if(Math.abs(r-p[a])+Math.abs(g-p[a+1])+Math.abs(b-p[a+2])>120)r=g=b=y;break}
    case 22:r=Math.abs(255-2*r);g=Math.abs(255-2*g);b=Math.abs(255-2*b);break;
    case 24:r=p[get(x+w*.015,j)];b=p[get(x-w*.015,j)+2];break;
    case 26:r=p[get(x+dx*w*.06,j)];b=p[get(x-dx*w*.06,j)+2];break;
    case 27:r=15+y*.24;g=42+y*.55;b=74+y*.73;break;
    case 28:r=255-r;g=255-g;b=255-b;break;
    case 29:r=clamp(510*m-30);g=255-Math.abs(510*m-255);b=clamp(300-510*m);break;
    case 31:r=g=b=((x%6-3)**2+(j%6-3)**2)<(1-m)*16?17:244;break;
   }
  }
  const tint=cold*(1-m)+warm*m;
  const base=(y-128)*co/100+128+lift;

  r=p[i]+t*(base+(r-y)*sa/100+red+tint-p[i]);
  g=p[i+1]+t*(base+(g-y)*sa/100+green-p[i+1]);
  b=p[i+2]+t*(base+(b-y)*sa/100+blue-tint-p[i+2]);
  if(s['Red fringe']||s['Blue fringe']){
   const X=(k/4)%w,Y=Math.floor(k/(4*w)),A=X-(w-1)/2,B=Y-(h-1)/2;
   const scale=(A*A+B*B)/(w*w+h*h)*.0008;
   if(s['Red fringe'])r+=channel(X+A*scale*s['Red fringe'],Y+B*scale*s['Red fringe'],0)-p[k];
   if(s['Blue fringe'])b+=channel(X+A*scale*s['Blue fringe'],Y+B*scale*s['Blue fringe'],2)-p[k+2];
  }
  if(s['Corner gain']){
   const boost=1+s['Corner gain']*.02*((u-.5)**2+(v-.5)**2);
   r*=boost;g*=boost;b*=boost;
  }
  const light=(.2126*r+.7152*g+.0722*b),mid=4*m*(1-m);
  const rr=hasBands?Math.max(0,r-Math.max(g,b))/160:0;
  const gg=hasBands?Math.max(0,g-Math.max(r,b))/160:0;
  const bb=hasBands?Math.max(0,b-Math.max(r,g))/160:0;
  const bands=rr*s['Red saturation']+gg*s['Green saturation']+bb*s['Blue saturation'];
  const sat=1+bands/100+s.Saturation/100+s.Vibrance/100*(s.Vibrance?1-(Math.max(r,g,b)-Math.min(r,g,b))/300:0);
  let offset=s.Contrast*(light-128)/100+s.Shadows*(1-m)**2+s.Highlights*m*m+s.Whites*Math.max(0,4*m-3)+s.Blacks*Math.max(0,1-4*m)+s['Mid curve']*mid+s['Top gradient']*(1-v)+s['Light subject']*(1-radial);
  offset+=rr*s['Red light']+gg*s['Green light']+bb*s['Blue light'];
  offset+=grain*(dot-.5)-(shade*t+s.Vignette)*clamp(d*2.2,0,1);
  if(s.Sharpen||s.Denoise){
   const orig=k===i?y:luma(p,i);
   const a=(luma(p,get(x+1,j))+luma(p,get(x-1,j))+luma(p,get(x,j-1))+luma(p,get(x,j+1)))/4;
   offset+=clamp(orig-a,-30,30)*(s.Sharpen/50-(Math.abs(orig-a)<18?s.Denoise/100:0));
  }
  if(s.Hue){
   let a=r-light,c=b-light;
   r=light+a*cs-c*sn;b=light+c*cs+a*sn;g=(light-.2126*r-.0722*b)/.7152;
  }
  const skin=r>g&&g>b&&r-b>12&&r-b<130?s['Skin warmth']*.4:0;
  r=(light+(r-light)*sat)*gain+offset+s.Temperature*.6+s.Tint*.22+s['Red curve']*mid+skin;
  g=(light+(g-light)*sat)*gain+offset-s.Tint*.45+s['Green curve']*mid;
  b=(light+(b-light)*sat)*gain+offset-s.Temperature*.6+s.Tint*.22+s['Blue curve']*mid-skin;
  if(blur){
   let a=radial*s['Blur outside']/100,glow=Math.max(0,luma(blur,i)-120)*.006;
   r+=(blur[i]-p[i])*a+(s.Bloom+s.Halation)*glow;
   g+=(blur[i+1]-p[i+1])*a+s.Bloom*glow;b+=(blur[i+2]-p[i+2])*a+s.Bloom*glow;
  }
  if(s.match){let z=((light-s.match[1])*(s.match[0]-1)+s.match[2]);r+=(z+s.match[3])*t;g+=(z+s.match[4])*t;b+=(z+s.match[5])*t}
  if(lut){applyCube(lut,r,g,b,rgb);r+=(rgb[0]-r)*t;g+=(rgb[1]-g)*t;b+=(rgb[2]-b)*t}
  out[i]=r;out[i+1]=g;out[i+2]=b;out[i+3]=p[i+3];
 }
 return {width:w,height:h,data:out};
}