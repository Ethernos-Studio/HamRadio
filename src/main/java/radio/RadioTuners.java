package radio;

import java.util.Map;
import java.util.Set;

/** Published nominal resistive matching range, with conservative simulation caps. */
final class RadioTuners {
    record Profile(double hfLimit,double sixLimit){
        double limit(long hz){var b=RadioCatalog.band(hz);return b==null?0:RadioCatalog.hf(hz)?hfLimit:b.name().equals("6 m")?sixLimit:0;}
    }
    private static final Map<String,Profile> BUILT_IN=Map.ofEntries(
        Map.entry("ic_7300",new Profile(3,3)),Map.entry("ic_7300mk2",new Profile(3,3)),Map.entry("ic_7610",new Profile(3,3)),Map.entry("ic_7760",new Profile(3,3)),
        Map.entry("ft_710",new Profile(3,3)),Map.entry("ft_991a",new Profile(3,3)),Map.entry("ftdx10",new Profile(3,3)),Map.entry("ftdx101d",new Profile(3,3)),
        Map.entry("ts_590sg",new Profile(3,3)),Map.entry("ts_890s",new Profile(3,3)),Map.entry("ts_990s",new Profile(3,3)),Map.entry("g90",new Profile(10,0)));
    private static final Map<String,Profile> EXTERNAL=Map.of("ic_7100",new Profile(3,2.5),"ic_705",new Profile(6,0),"ic_718",new Profile(3,0),"ft_891",new Profile(3,3));
    private static final Set<String> LEGACY=Set.of("ic_7100","ic_705","ic_718","ft_891");
    static boolean builtIn(String id){return BUILT_IN.containsKey(id);}
    static boolean external(RadioCatalog.Model m){return m!=null&&!m.handheld()&&(LEGACY.contains(m.id())||m.id().contains(":")&&RadioCatalog.DEFAULT_BANDS.stream().anyMatch(b->RadioCatalog.hf(b.home())&&m.supports(b)));}
    static double limit(RadioCatalog.Model m,boolean installed,long hz){
        double built=BUILT_IN.getOrDefault(m.id(),new Profile(0,0)).limit(hz);if(built>0)return built;
        return installed&&external(m)?EXTERNAL.getOrDefault(m.id(),new Profile(TunerMatch.LIMIT,0)).limit(hz):0;
    }
    static boolean couplerAllows(boolean required,boolean matched,double raw){return !required||matched||Double.isFinite(raw)&&raw<=1.5;}
}
