'use strict';
let rack=null,cinemaGain=0;
function advanceFocus(now){
 if(!rack)return;
 const t=clamp((now-rack.time)/1200,0,1),blend=t*t*(3-2*t);
 settings.cx=rack.x+(rack.tx-rack.x)*blend;
 settings.cy=rack.y+(rack.ty-rack.y)*blend;
 if(t===1)rack=null;
}
function cinematic(s){
 if(!$('cinema').checked)return s;
 return {...s,Exposure:clamp(s.Exposure+cinemaGain,-3,3),'Blur outside':Math.max(40,s['Blur outside']),Radius:Math.min(21,s.Radius)};
}
function exposureRamp(m){
 if(!$('cinema').checked){cinemaGain=0;return}
 const change=m.high>.08?-.14:clamp(Math.log2(119/Math.max(12,m.avg))*.16,-.1,.1);
 cinemaGain=clamp(cinemaGain+change,-.85,.85);
}
function initDirector(){
 $('cinema').onchange=()=>{
  cinemaGain=0;rack=null;
  if($('cinema').checked){
   settings.ratio='2.39:1';
   say('Tap to move the blur mask · Brightness follows the scene');
  }else settings.ratio='Source';
  commit();
 };
 on('personal',()=>{
  if(!recipes.length)throw Error('Save some recipes in Library first');
  const saved=recipes.slice(0,12).map(validateRecipe);
  const grade=copy(defaults);
  for(let group of ['Light','Colour','HSL bands','Detail'])for(let k of Object.keys(controls[group])){
   let a=saved.map(s=>s[k]).sort((a,b)=>a-b);grade[k]=a[Math.floor(a.length/2)];
  }
  const votes=new Map();
  for(let s of saved)votes.set(s.look,(votes.get(s.look)||0)+1);
  grade.look=Array.from(votes).sort((a,b)=>b[1]-a[1])[0][0];
  settings=grade;lut=null;commit();say('Based on '+saved.length+' recent saved recipes');
 });
 on('calibrate',()=>{
  const c=raster(source(),250),p=ctx(c).getImageData(c.width*.42|0,c.height*.42|0,Math.max(1,c.width*.16|0),Math.max(1,c.height*.16|0));
  const m=analyze(p);
  if(m.avg<32||m.avg>231||m.std>30)throw Error('Fill the centre with an evenly lit neutral grey card');
  settings.Temperature=Math.round(clamp((m.cast[2]-m.cast[0])/1.2,-100,100));
  settings.Tint=Math.round(clamp((m.cast[1]-(m.cast[2]+m.cast[0])/2)/.67,-100,100));
  commit();say('Neutral correction applied · Save a recipe to reuse');
 });
}