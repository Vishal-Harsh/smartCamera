import in.smartcamera.photo.Looks;
import in.smartcamera.photo.Recipe;
import javax.tools.*;
import com.sun.source.util.JavacTask;
import java.io.File;
import java.util.*;
public class Check {
    static void check(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        var compiler=ToolProvider.getSystemJavaCompiler();
        var errors=new DiagnosticCollector<JavaFileObject>();
        try(var fm=compiler.getStandardFileManager(errors,null,null)){
            var files=new File("app/src/main/java/in/smartcamera/photo").listFiles();
            check(files.length>=6);
            ((JavacTask)compiler.getTask(null,fm,errors,List.of("--release","17"),null,fm.getJavaFileObjects(files))).parse();
            System.out.println(errors.getDiagnostics());
            check(errors.getDiagnostics().isEmpty());
        }
        for(int i=0;i<6;i++){
            for(int s=0;s<=100;s++){
                float[] m=Looks.matrix(i,s);
                check(m.length==20&&m[18]==1);
                for(int j=0;j<20;j++){
                    check(Float.isFinite(m[j]));
                    if(i==0||s==0)check(Math.abs(m[j]-(j%6==0?1:0))<.00001);
                    if(i==4&&s==100&&j<15)check(m[j]==m[j%5]);
                }
            }
            check(Arrays.equals(Looks.matrix(i,101),Looks.matrix(i,100)));
            check(Arrays.equals(Looks.matrix(i,-1),Looks.matrix(i,0)));
        }
        int[] neutral={0xff404040,0xff808080,0xffc0c0c0};
        int[] warm={0xff603824,0xffa07860,0xffe0b8a0};
        float[] match=Recipe.match(neutral,warm);
        if(args.length>0){
            float[] browser=Recipe.decode(args[0]);
            for(int i=0;i<20;i++)check(Math.abs(browser[i]-match[i])<.0001);
            System.out.println("Browser to Android recipe parity passed");
        }
        check(match[4]>match[14]);
        check(Arrays.equals(Recipe.mix(match,0),Looks.matrix(0,0)));
        check(Arrays.equals(Recipe.match(neutral,neutral),Looks.matrix(0,0)));
        check(Arrays.equals(Recipe.decode(Recipe.encode(match)),match));
        for(String bad:new String[]{"", "SC1-"+"!".repeat(64),"SC1-"+"_".repeat(64)}){
            try{Recipe.decode(bad);throw new AssertionError();}catch(IllegalArgumentException expected){}
        }
        System.out.println("Recipe matching, round trip and rejection passed");
        System.out.println("Java syntax and 606 filter settings passed");
    }
}