package radio;

import java.util.List;
import java.util.Locale;

/** Plain in-game standard QSO text, not an FT8 bitstream encoder. */
public final class Ft8Messages {
    private Ft8Messages(){}
    public record Cq(String call,String grid){}
    public static String normalize(String text){return text.strip().toUpperCase(Locale.ROOT);}
    public static boolean call(String s){return s.matches("[A-Z0-9/]{3,12}")&&s.matches(".*[0-9].*")&&s.matches(".*[A-Z].*")&&!s.startsWith("/")&&!s.endsWith("/")&&!s.contains("//");}
    public static String locator(String value){
        if(value==null)return null;
        String normalized=normalize(value);
        if(normalized.isEmpty())return normalized;
        if(!normalized.matches("[A-R]{2}[0-9]{2}([A-X]{2}([0-9]{2})?)?"))return null;
        return grid(normalized.substring(0,4))?normalized:null;
    }
    public static String grid4(String value){
        String parsed=locator(value);
        return parsed==null||parsed.isEmpty()?"":parsed.substring(0,4);
    }
    static String autoReply(String own,String peer,boolean called,String text,int snr,boolean rrr){
        if(!call(own)||!standardText(text))return "";
        var cq=cq(text);
        if(cq!=null)return peer.isEmpty()&&!called?standard(own,cq.call(),"",snr,rrr).get(1):"";
        String[] words=text.split(" ");
        if(!own.equals(words[0])||(!peer.equals(words[1])&&!(called&&peer.isEmpty())))return "";
        var frames=standard(own,words[1],"",snr,rrr);
        return switch(words[2]){
            case "RR73","RRR"->frames.get(4);
            case "73"->"";
            default->words[2].startsWith("R")&&!grid(words[2])?frames.get(3):
                      grid(words[2])?frames.get(1):frames.get(2);
        };
    }
    public static boolean grid(String s){return s.matches("[A-R]{2}[0-9]{2}")&&!s.equals("RR73");}
    public static Cq cq(String text){String[] p=normalize(text).split("\\s+");
        if(p.length<2||!p[0].equals("CQ"))return null;
        int i=p.length>=3&&!call(p[1])?2:1;
        if(i>=p.length||!call(p[i]))return null;
        return new Cq(p[i],i+1<p.length&&grid(p[i+1])?p[i+1]:"");
    }
    public static boolean relevant(String text,String mine,String peer){
        String[] p=normalize(text).split("\\s+");
        if(p.length<2)return false;
        return !mine.isEmpty()&&(p[0].equals(mine)||p[1].equals(mine))||!peer.isEmpty()&&(p[0].equals(peer)||p[1].equals(peer)||cq(text)!=null&&cq(text).call.equals(peer));
    }
    public static String report(int db){return String.format(Locale.ROOT,"%s%02d",db<0?"-":"+",Math.abs(db));}
    public static List<String> standard(String my,String dx,String grid,Integer db,boolean rrr){
        my=normalize(my);dx=normalize(dx);grid=normalize(grid);boolean own=call(my),pair=own&&call(dx)&&!my.equals(dx),g=grid(grid),measured=db!=null&&db>=-50&&db<=49;
        String base=dx+" "+my+" ";
        return List.of(pair&&g?base+grid:"",pair&&measured?base+report(db):"",pair&&measured?base+"R"+report(db):"",pair?base+(rrr?"RRR":"RR73"):"",pair?base+"73":"",own&&g?"CQ "+my+" "+grid:"");
    }
    static boolean standardText(String text){
        String[] p=text.split(" ",-1);
        if(p.length!=3||!call(p[1]))return false;
        if(p[0].equals("CQ"))return grid(p[2]);
        return call(p[0])&&!p[0].equals(p[1])&&(grid(p[2])||p[2].matches("R?[+-][0-4][0-9]|R?-50|RR73|RRR|73"));
    }
    static String validationError(String text){
        if(text==null||text.isBlank())return "未排队：报文为空";
        if(text.length()>120)return "未排队：报文超过 120 字";
        if(text.chars().anyMatch(Character::isISOControl))return "未排队：含非法字符";
        if(!standardText(normalize(text)))return "未排队：不是标准 FT8 报文";
        return "";
    }
    static long nextSlot(long tick){return (Math.floorDiv(tick,300)+1)*300;}
}
