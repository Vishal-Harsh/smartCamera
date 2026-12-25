package in.smartcamera.photo;

public final class Looks {
    public static final String[] names = {"True", "Honey", "Coast", "Film", "Noir", "Pop"};
    // saturation, contrast, red/green/blue offsets in 8-bit space
    static final float[][] recipes = {
        {1,1,0,0,0}, {1.08f,1.03f,10,3,-10}, {.92f,1.06f,-9,3,12},
        {.78f,.88f,8,2,-2}, {0,1.19f,0,0,0}, {1.32f,1.1f,0,0,0}
    };
    public static float[] matrix(int index, int strength) {
        float mix = Math.max(0, Math.min(strength,100))/100f;
        float[] p = recipes[index], lum = {.2126f,.7152f,.0722f};
        float[] m = new float[20];
        m[18] = 1;
        for (int i=0;i<3;i++) {
            for (int j=0;j<3;j++) {
                float id = i==j ? 1 : 0;
                m[i*5+j] = id*(1-mix)+mix*p[1]*(id*p[0]+lum[j]*(1-p[0]));
            }
            m[i*5+4] = mix*(128*(1-p[1])+p[i+2]);
        }
        return m;
    }
}