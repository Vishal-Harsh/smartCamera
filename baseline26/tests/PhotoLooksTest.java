package in.smartcamera.photo;
import java.util.*;
public class PhotoLooksTest {
    public static void main(String[] args)throws Exception{
        int[] opens={0};
        PhotoLooks.Store store=new PhotoLooks.Store(name->{
            opens[0]++;
            return java.nio.file.Files.newInputStream(java.nio.file.Path.of("app/src/main/filters",name));
        });
        if(PhotoLooks.NAMES.length!=17||store.load(0,100)!=null||store.load(1,0)!=null)throw new AssertionError("Original path");
        if(opens[0]!=0)throw new AssertionError("Original opened a filter");
        var first=store.load(1,100);
        for(int strength=1;strength<=100;strength++){
            var selection=store.load(1,strength);
            if(selection.lut!=first.lut)throw new AssertionError("Slider rebuilt table");
            float[] approx=selection.previewMatrix();
            for(float value:approx)if(!Float.isFinite(value))throw new AssertionError("Matrix");
            if(approx[18]!=1)throw new AssertionError("Alpha");
        }
        store.load(2,100);store.load(1,60);
        if(opens[0]!=2)throw new AssertionError("Recent LUT reload");
        store.load(3,100);store.load(2,100);
        if(opens[0]!=4)throw new AssertionError("Cache eviction");
        try{
            new PhotoLooks.Store(name->new java.io.ByteArrayInputStream(new byte[5])).load(1,100);
            throw new AssertionError("Corrupt LUT accepted");
        }catch(java.io.IOException expected){}
        Map<String,Integer> groups=new HashMap<>();
        for(String g:PhotoLooks.GROUPS)groups.merge(g,1,Integer::sum);
        if(!groups.equals(Map.of("Cinema",3,"Film",11,"Art",3)))throw new AssertionError(groups);
        int w=141,h=103;int[] src=new int[w*h];
        for(int y=0;y<h;y++)for(int x=0;x<w;x++)src[y*w+x]=PhotoLooks.pack((x*5+y*3)%256,(x*2+y*9)%256,(x*11+y*4)%256);
        List<int[]> film=new ArrayList<>();List<String> filmNames=new ArrayList<>();
        Set<Integer> signatures=new HashSet<>();signatures.add(Arrays.hashCode(src));
        for(int look=1;look<17;look++){
            var full=store.load(look,100);var half=store.load(look,50);int[] result=new int[src.length];
            for(int y=0;y<h;y++)for(int x=0;x<w;x++){
                int i=y*w+x,p=src[i],q=PhotoLooks.pixel(src,w,h,x,y,full),m=PhotoLooks.pixel(src,w,h,x,y,half);
                result[i]=q;
                if(PhotoLooks.pixel(src,w,h,x,y,null)!=p||m!=PhotoLooks.blend(p,q,.5f))throw new AssertionError("Strength: "+look);
            }
            if(PhotoLooks.GROUPS[look].equals("Film")){
                for(int k=0;k<film.size();k++){
                    long distance=0;int[] prev=film.get(k);
                    for(int i=0;i<result.length;i++)distance+=Math.abs(PhotoLooks.r(result[i])-PhotoLooks.r(prev[i]))+Math.abs(PhotoLooks.g(result[i])-PhotoLooks.g(prev[i]))+Math.abs(PhotoLooks.b(result[i])-PhotoLooks.b(prev[i]));
                    if(distance/(3.0*result.length)<3.0)throw new AssertionError("Film grades visually too close: "+PhotoLooks.NAMES[look]+" / "+filmNames.get(k));
                }
                film.add(result);filmNames.add(PhotoLooks.NAMES[look]);
            }
            if(!signatures.add(Arrays.hashCode(result)))throw new AssertionError("Duplicate or unchanged look: "+PhotoLooks.NAMES[look]);
        }
        int neutral=PhotoLooks.pack(128,128,128);
        int cold=PhotoLooks.color(neutral,store.load(1,100));
        int warm=PhotoLooks.color(neutral,store.load(7,100));
        if(PhotoLooks.b(cold)<=PhotoLooks.r(cold)+10||PhotoLooks.r(warm)<=PhotoLooks.b(warm)+15)
            throw new AssertionError("Cold cinema vs golden sunlight");
        if(store.load(12,100).profile.glow<.5f||store.load(15,100).profile.spatial!=PhotoLooks.INK)
            throw new AssertionError("Reference-specific optical/art channels");
        System.out.println("17 reference looks, original bypass, groups and strength passed");
    }
}
