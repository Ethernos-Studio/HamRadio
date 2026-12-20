package radio;

/** ITU-R P.838-3, equations 1–5, tables 1–4; table 5 is an independent regression reference. */
final class RainAttenuation {
    private static final double[][] KH={{-5.33980,-.10008,1.13098},{-.35351,1.26970,.45400},{-.23789,.86036,.15354},{-.94158,.64552,.16817}};
    private static final double[][] KV={{-3.80595,.56934,.81061},{-3.44965,-.22911,.51059},{-.39902,.73042,.11899},{.50167,1.07319,.27195}};
    private static final double[][] AH={{-.14318,1.82442,-.55187},{.29591,.77564,.19822},{.32177,.63773,.13164},{-5.37610,-.96230,1.47828},{16.1721,-3.29980,3.43990}};
    private static final double[][] AV={{-.07771,2.33840,-.76284},{.56727,.95545,.54039},{-.20238,1.14520,.26809},{-48.2991,.791669,.116226},{48.5833,.791459,.116479}};
    private static double fit(double x,double[][] rows,double slope,double offset){
        double y=slope*x+offset;
        for(var row:rows){double z=(x-row[1])/row[2];y+=row[0]*Math.exp(-z*z);}
        return y;
    }
    static double specific(double ghz,double mmHour,double elevation,double tilt){
        if(!Double.isFinite(ghz)||!Double.isFinite(mmHour)||ghz<6||ghz>1000||mmHour<=0)return 0;
        double x=Math.log10(ghz),kh=Math.pow(10,fit(x,KH,-.18961,.71147)),kv=Math.pow(10,fit(x,KV,-.16398,.63297));
        double ah=fit(x,AH,.67849,-1.95537),av=fit(x,AV,-.053739,.83433);
        double c=Math.cos(elevation),w=c*c*Math.cos(2*tilt);
        double k=(kh+kv+(kh-kv)*w)/2,alpha=(kh*ah+kv*av+(kh*ah-kv*av)*w)/(2*k);
        return k*Math.pow(mmHour,alpha);
    }
    private RainAttenuation(){}
}
