package radio;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Real-equipment landmarks shared by the playable fascia and the generated Java models. */
public final class FrontPanels {
    public record Rect(int x,int y,int w,int h){
        static Rect parse(String text){var p=Arrays.stream(text.split(",")).mapToInt(Integer::parseInt).toArray();
            if(p.length!=4||p[0]<0||p[1]<0||p[2]<=0||p[3]<=0||p[0]+p[2]>100||p[1]+p[3]>100)throw new IllegalArgumentException(text);
            return new Rect(p[0],p[1],p[2],p[3]);}
    }
    public record Key(String legend,String action,Rect region){
        static Key parse(String text){String[] a=text.split(":",3);return new Key(a[0],a[1],Rect.parse(a[2]));}
        public boolean round(){return Set.of("dial","sql","power").contains(action)&&!(legend.equals("B")||legend.equals("MULTI")&&region.h<20);}
    }
    public record Face(int width,int height,int depth,List<Rect> displays,String style,String meter,List<Key> keys,String chassis){
        public boolean hand(){return chassis.contains("/");}
    }
    public static final Map<String,Face> ALL=load();
    public static Face of(String id){return ALL.get(id);}
    private static Map<String,Face> load(){
        try(var s=FrontPanels.class.getResourceAsStream("/assets/hamradio/radio_panels.tsv");var in=new BufferedReader(new InputStreamReader(Objects.requireNonNull(s),StandardCharsets.UTF_8))){
            Map<String,Face> out=new LinkedHashMap<>();
            for(String line;(line=in.readLine())!=null;){
                if(line.isBlank()||line.startsWith("#"))continue;
                String[] t=line.split("\\|",-1);int[] d=Arrays.stream(t[1].split(",")).mapToInt(Integer::parseInt).toArray();
                var displays=Arrays.stream(t[2].split(";")).map(Rect::parse).toList();var keys=Arrays.stream(t[5].split(";")).map(Key::parse).toList();
                if(out.putIfAbsent(t[0],new Face(d[0],d[1],d[2],displays,t[3],t[4],keys,t[6]))!=null)throw new IllegalArgumentException(t[0]);
            }return Collections.unmodifiableMap(out);
        }catch(IOException ex){throw new UncheckedIOException(ex);}
    }
    private FrontPanels(){}
}
