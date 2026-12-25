package in.smartcamera.photo;

import android.graphics.*;
import androidx.annotation.RequiresApi;

/** A single live pass. A small fixed sample kernel approximates the still renderer's optics. */
@RequiresApi(33)
final class GpuLook {
    private static final String SOURCE="""
        uniform shader image;
        uniform shader table;
        uniform float2 resolution;
        uniform float3 finish;
        uniform float3 optics;
        uniform float rolloff;
        float3 readColor(float2 xy) {
            return float3(image.eval(clamp(xy,float2(0.5),resolution-0.5)).rgb);
        }
        float3 grade(float3 rgb) {
            float3 p=clamp(rgb,0.0,1.0)*32.0;
            float z=min(31.0,floor(p.b));
            float2 c=float2(z*33.0+p.r+0.5,p.g+0.5);
            return mix(float3(table.eval(c).rgb),float3(table.eval(c+float2(33.0,0.0)).rgb),p.b-z);
        }
        float luma(float3 p) { return dot(p,float3(54.0,183.0,19.0)/256.0); }
        float3 bright(float3 p) { return p*clamp((luma(p)*255.0-130.0)/125.0,0.0,1.0); }
        half4 main(float2 xy) {
            half4 src=image.eval(xy);
            if(src.a<0.001) return src;
            float3 p=float3(src.rgb);
            float2 d=xy/resolution-0.5;
            float unit=min(resolution.x,resolution.y);
            float kind=optics.x;
            float3 q=p;
            float edge=0.0;
            if(kind==1.0 || kind>=4.0){
                float stepSize=max(1.0,unit*(kind==1.0?0.006:0.0025));
                float2 dx=float2(stepSize,0.0),dy=float2(0.0,stepSize);
                float3 l=readColor(xy-dx),r=readColor(xy+dx);
                float3 u=readColor(xy-dy),v=readColor(xy+dy);
                q=mix(p,(l+r+u+v)*0.25,optics.y);
                if(kind==1.0){
                    float2 a=dx*2.7,b=dy*2.7;
                    float3 halo=(bright(readColor(xy+a))+bright(readColor(xy-a))+
                        bright(readColor(xy+b))+bright(readColor(xy-b)))*0.25;
                    float room=1.0-max(q.r,max(q.g,q.b));
                    q+=mix(bright(q),halo,0.66)*mix(1.0,room*room,rolloff)*optics.z*float3(1.0,0.90,0.79);
                }else{
                    edge=(abs(luma(l)-luma(r))+abs(luma(u)-luma(v)))*255.0;
                }
            }else if(kind==2.0 || kind==3.0){
                float radius=clamp(dot(d,d)*3.8,0.0,1.0);
                float2 dir=unit*0.045*radius*float2(1.0,0.65);
                float3 smear=(readColor(xy-dir)+readColor(xy+dir*0.7))*0.5;
                q=mix(p,smear,optics.y*radius)+bright(smear)*optics.z*float3(1.0,1.0,0.6);
            }
            q=grade(q);
            float noise=fract(sin(dot(floor(xy),float2(12.9898,78.233)))*43758.5453)-0.5;
            if(kind==4.0){
                q=mix(floor(q*255.0/42.0+0.5)*42.0/255.0,float3(19.0,25.0,35.0)/255.0,clamp((edge-13.0)/50.0,0.0,0.8));
            }else if(kind==5.0){
                float3 paper=float3(238.0,228.0,207.0)/255.0;
                q=mix(mix(q,paper,0.26),float3(64.0,55.0,45.0)/255.0,clamp((edge-7.0)/52.0,0.0,0.72));
                q=mix(q,paper,clamp((max(abs(d.x),abs(d.y))-0.43-(noise+0.5)*0.035)*20.0,0.0,1.0));
            }
            float lum=luma(q);
            q=clamp(q+(noise*finish.x*(0.45+0.55*4.0*lum*(1.0-lum))-finish.y*3.0*dot(d,d))/255.0,0.0,1.0);
            return half4(half3(mix(p,q,finish.z)),src.a);
        }
        """;
    private final RuntimeShader shader=new RuntimeShader(SOURCE);
    private PhotoLooks.Profile bound;
    RenderEffect effect(PhotoLooks.Selection s,int width,int height){
        if(bound!=s.profile){
            Bitmap lut=Bitmap.createBitmap(s.lut,PhotoLooks.SIZE*PhotoLooks.SIZE,PhotoLooks.SIZE,Bitmap.Config.ARGB_8888);
            BitmapShader sampler=new BitmapShader(lut,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);
            sampler.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
            shader.setInputShader("table",sampler);
            shader.setFloatUniform("optics",s.profile.spatial,s.profile.softness,s.profile.glow);
            shader.setFloatUniform("rolloff",PhotoLooks.priority(s.index)?1f:0f);
            bound=s.profile;
        }
        shader.setFloatUniform("resolution",width,height);
        shader.setFloatUniform("finish",bound.grain,bound.vignette,s.strength);
        return RenderEffect.createRuntimeShaderEffect(shader,"image");
    }
}
