package radio;

import java.util.*;
public final class RadioCatalog {
    private RadioCatalog() {}
    public enum Mode {
        // Keep declaration order stable: channel audio packets carry Mode.ordinal() on the wire.
        AM, USB, LSB, FM, NFM, CW, DSTAR, C4FM, APRS, FT8;
        public boolean voice(){return ordinal()<5;}
        public boolean carrierOnly(){return this==DSTAR||this==C4FM;}
        public boolean fm(){return this==FM||this==NFM;}
        public int bandwidth(){return switch(this){case AM->6000;case USB,LSB->2700;case FM->16000;case APRS->12000;case NFM,DSTAR,C4FM->10000;case CW->500;case FT8->80;};}
        public double requiredSnr(){return switch(this){case FT8->-8;case CW->0;case USB,LSB->1;case AM->4;case FM,NFM,DSTAR,C4FM->10;case APRS->12;};}
    }
    public record Band(String name,long low,long high,long home) { public boolean has(long f){return f>=low&&f<=high;} }
    private static Band b(String n,long lo,long hi,long f){return new Band(n,lo,hi,f);}
    public static final List<Band> DEFAULT_BANDS=List.of(b("160 m",1800000,2000000,1900000),b("80/75 m",3500000,4000000,3700000),b("60 m",5250000,5450000,5357000),b("40 m",7000000,7300000,7100000),b("30 m",10100000,10150000,10136000),b("20 m",14000000,14350000,14200000),b("17 m",18068000,18168000,18100000),b("15 m",21000000,21450000,21200000),b("12 m",24890000,24990000,24915000),b("10 m",28000000,29700000,28500000),b("6 m",50000000,54000000,50125000),b("2 m",144000000,148000000,145500000),b("1.25 m",222000000,225000000,223500000),b("70 cm",420000000,450000000,433500000),b("23 cm",1240000000,1300000000,1296000000));
    public static final List<Band> MICROWAVE=List.of(b("17 cm（游戏自定义）",1755000000L,1770000000L,1763500000L), b("13 cm",2300000000L,2450000000L,2400100000L), b("6 cm",5650000000L,5850000000L,5760100000L), b("3 cm",10000000000L,10500000000L,10368100000L));
    public static volatile List<Band> bands=withMicrowave(DEFAULT_BANDS,true);
    static List<Band> withMicrowave(List<Band> base,boolean game17){var out=new ArrayList<>(base);for(Band b:MICROWAVE)if(game17||!b.name.startsWith("17 cm"))out.add(b);return List.copyOf(out);}
    static boolean microwave(Band band){return band!=null&&MICROWAVE.stream().anyMatch(b->b.name.equals(band.name));}
    static boolean dual(Model m){return m!=null&&m.bandSet.contains("V")&&m.bandSet.contains("U")&&(m.modes.contains(Mode.FM)||m.modes.contains(Mode.NFM))&&!m.id.equals("repeater");}
    static boolean hf(long hz){return hz>0&&hz<=30_000_000;}
    static Band resonant(String name){return bands.stream().filter(b->b.name.equals(name)).findFirst().orElse(null);}

    public static volatile double distanceScale=25;
    public static Band band(long hz){return bands.stream().filter(b->b.has(hz)).findFirst().orElse(null);}
    public static final int[] STEPS={10,100,500,1000,2500,5000,6250,10000,12500,25000,50000};
    public record Model(String id,String maker,String label,boolean handheld,double[] powers,Set<Mode> modes,String bandSet) {
        public boolean supports(Band b){return b!=null&&(id.contains(":")?Arrays.asList(bandSet.split("\\|")).contains(b.name):switch(b.name()){
            case "6 m" -> bandSet.contains("6"); case "2 m"->bandSet.contains("V"); case "70 cm"->bandSet.contains("U");
            case "1.25 m"->bandSet.contains("T");case "23 cm"->bandSet.contains("L");default->microwave(b)?bandSet.contains("M"):bandSet.contains("H");});}
        public boolean allowed(long hz,Mode mode){return mode!=null&&!mode.carrierOnly()&&supports(band(hz))&&(modes.contains(mode)||mode==Mode.APRS&&hz==10_147_600&&(modes.contains(Mode.USB)||modes.contains(Mode.LSB)))
            && (!microwave(band(hz)) || mode!=Mode.APRS && mode!=Mode.FT8) && (mode!=Mode.APRS||radio.aprs.Afsk.profile(hz)!=null) && (mode!=Mode.FT8||!microwave(band(hz)));}
        public double max(long h,Mode m){double p=powers[powers.length-1];Band b=band(h); if(b==null)return p;
           if(id.equals("ic_9700"))p=b.name.equals("23 cm")?10:b.name.equals("70 cm")?75:100;
           if(id.equals("ft_991a")&&(b.name.equals("2 m")||b.name.equals("70 cm")))p=50;
           if(id.equals("ic_905")&&microwave(b))p=b.name.equals("3 cm")?.5:2;
           if(id.equals("ic_7100"))p=b.name.equals("70 cm")?35:b.name.equals("2 m")?50:100;
           if(id.equals("th_d75a")&&b.name.equals("1.25 m"))p=5;
           if(m==Mode.AM)p*=.25;
           return p;}
        public double watts(long h,Mode m,int idx){return Math.min(powers[Math.clamp(idx,0,powers.length-1)],max(h,m));}
        public long home(){if(id.contains(":"))return bands.stream().filter(this::supports).findFirst().map(Band::home).orElse(145500000L);return bandSet.contains("H")?14200000:bandSet.contains("V")?145500000:bandSet.contains("U")?433500000:bands.stream().filter(this::supports).findFirst().map(Band::home).orElse(145500000L);}
        public Mode initial(){Mode preferred=hf(home())?Mode.USB:Mode.FM;return modes.contains(preferred)?preferred:modes.stream().min(Comparator.naturalOrder()).orElse(Mode.FM);}
    }
    private static final Set<Mode> FM=Set.of(Mode.FM,Mode.NFM), C4=Set.of(Mode.FM,Mode.NFM), DS=Set.of(Mode.FM,Mode.NFM), DSAPRS=Set.of(Mode.FM,Mode.NFM,Mode.APRS);
    private static final Set<Mode> HF=Set.of(Mode.AM,Mode.USB,Mode.LSB,Mode.FM,Mode.NFM,Mode.CW,Mode.FT8), VU=Set.of(Mode.AM,Mode.USB,Mode.LSB,Mode.FM,Mode.NFM,Mode.CW), VUDATA=Set.of(Mode.AM,Mode.USB,Mode.LSB,Mode.FM,Mode.NFM,Mode.CW,Mode.FT8), ALL=Set.of(Mode.AM,Mode.USB,Mode.LSB,Mode.FM,Mode.NFM,Mode.CW,Mode.FT8);
    private static Model m(String id,String maker,String name,boolean hand,String b,Set<Mode> modes,double... w){return new Model(id,maker,name,hand,w,modes,b);}
    public static final List<Model> MODELS=AddedModels.include(List.of(
        m("uv_5r","BaoFeng","UV-5R",true,"VU",FM,1,4),m("ft_60r","Yaesu","FT-60R",true,"VU",FM,.5,2,5),m("ft_65r","Yaesu","FT-65R",true,"VU",FM,.5,2.5,5),m("ft_70dr","Yaesu","FT-70DR",true,"VU",C4,.5,2,5),
        m("id_50a","Icom","ID-50A",true,"VU",DS,.1,.5,1,2.5,5),m("id_52a_plus","Icom","ID-52A PLUS",true,"VU",DS,.1,.5,1,2.5,5),m("th_d75a","Kenwood","TH-D75A",true,"VTU",DSAPRS,.05,.5,2,5),m("uv_k5","泉盛","UV-K5",true,"VU",FM,1,2.5,5),m("uv_k6","泉盛","UV-K6",true,"VU",FM,1,2.5,5),
        m("ic_7300","Icom","IC-7300",false,"H6",HF,5,25,50,100),m("ic_7610","Icom","IC-7610",false,"H6",HF,5,25,50,100),m("ic_9700","Icom","IC-9700",false,"VUL",VUDATA,2,5,10,25,50,75,100),m("ic_2730a","Icom","IC-2730A",false,"VU",FM,5,15,50),m("ft_991a","Yaesu","FT-991A",false,"H6VU",ALL,5,25,50,100),m("ft_710","Yaesu","FT-710",false,"H6",HF,5,25,50,100),m("ft_891","Yaesu","FT-891",false,"H6",HF,5,25,50,100),m("ts_590sg","Kenwood","TS-590SG",false,"H6",HF,5,25,50,100),m("g90","Xiegu","G90",false,"H",Set.of(Mode.AM,Mode.USB,Mode.LSB,Mode.CW,Mode.FT8),1,5,10,20)));
    static void registerExtension(radio.api.ModelExtension.Spec spec,String namespace){
        Objects.requireNonNull(spec);
        var id=Objects.requireNonNull(spec.id());String key=id.toString();
        if(namespace.equals("hamradio")||namespace.equals("minecraft")||!namespace.equals(id.getNamespace())||BY_ID.containsKey(key)||spec.maker()==null||spec.label()==null||spec.maker().isBlank()||spec.label().isBlank()||spec.maker().length()>64||spec.label().length()>64)throw new IllegalArgumentException("Invalid or duplicate model "+key);
        var watt=Objects.requireNonNull(spec.watts());var modes=spec.modes().stream().filter(m->m!=null&&!m.carrierOnly()).collect(java.util.stream.Collectors.toUnmodifiableSet());var bands=Set.copyOf(spec.bands());
        var known=withMicrowave(DEFAULT_BANDS,true);var powers=watt.stream().mapToDouble(Double::doubleValue).toArray();
        if(powers.length==0||powers.length>12||Arrays.stream(powers).anyMatch(w->!Double.isFinite(w)||w<=0||w>1500)||modes.isEmpty()||bands.isEmpty()||bands.stream().anyMatch(s->known.stream().noneMatch(b->b.name.equals(s)))) throw new IllegalArgumentException("Invalid equipment profile "+key);
        for(int i=1;i<powers.length;i++)if(powers[i]<=powers[i-1])throw new IllegalArgumentException("Power steps must be ordered "+key);
        BY_ID.put(key,new Model(key,spec.maker(),spec.label(),spec.handheld(),powers,modes,String.join("|",bands)));
    }
    public static final Map<String,Model> BY_ID=new LinkedHashMap<>();
    static {for(Model m:MODELS) BY_ID.put(m.id,m);}
    static String antennaGroup(Band b){
        if(b==null)return "";
        if(microwave(b))return "microwave";
        return switch(b.name){case "2 m","70 cm"->"UV";case "160 m","6 m","1.25 m","23 cm"->b.name;default->hf(b.home)?"HF":b.name;};
    }
    public static long geometryFrequency(long hz){return hz>=420_000_000&&hz<=450_000_000||hz>=144_000_000&&hz<=148_000_000?145_500_000L:hz;}
    static long geometryFrequency(Band b,boolean low){return antennaGroup(b).equals("UV")?145_500_000L:low?b.low:b.home;}
    /** Physical rod dimension frequency: new precision Yagis use the actual band's wavelength rather than 145.5 MHz UV collapse. */
    static long geometryHz(String kind,Band b,boolean low){if(b==null)return 0;return YagiDesign.isKind(kind)?(low?b.low():b.home()):geometryFrequency(b,low);}
    public static boolean compatibleAntenna(String id,Band b){
        if(b==null)return false;
        String group=antennaGroup(b);
        return switch(id){
            case "microwave_dish"->group.equals("microwave");
            case "inverted_v_160"->group.equals("160 m");
            case "uv_antenna"->group.equals("UV");
            case RotatorGeometry.KIND->group.equals("UV")||group.equals("HF");
            case "portable_hf"->group.equals("HF");
            case "rubber_duck","portable_yagi"->group.equals("UV")||group.equals("1.25 m");
            case "horizontal_dipole","upright_v","inverted_v"->group.equals("HF")||group.equals("6 m");
            case "gp","yagi"->Set.of("HF","UV","6 m","1.25 m","23 cm").contains(group);
            case "yagi_long","yagi_array_2x2","yagi_array_2x4","rotator_long","rotator_array_2x2","rotator_array_2x4"->group.equals("UV")||group.equals("1.25 m");
            default->false;
        };
    }
    static boolean sameDeployment(String kind,Band installed,Band requested){
        return compatibleAntenna(kind,installed)&&compatibleAntenna(kind,requested)&&antennaGroup(installed).equals(antennaGroup(requested));
    }
    static boolean antennaTuned(String kind,Band installed,Band requested){
        if(YagiDesign.isKind(kind))return installed!=null&&requested!=null&&installed.name.equals(requested.name)&&compatibleAntenna(kind,installed);
        return sameDeployment(kind,installed,requested)&&(antennaGroup(installed).equals("UV")||installed.name.equals(requested.name));
    }
}
