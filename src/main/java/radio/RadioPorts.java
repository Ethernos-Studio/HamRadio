package radio;

import java.util.*;
import radio.RadioCatalog.Band;

final class RadioPorts {
    record Port(String label,double x,double y,boolean rxOnly,String band){boolean accepts(Band b,boolean tx){return b!=null&&(!tx||!rxOnly)&&(band.isEmpty()||band.equals(b.name())||band.equals("HF+6")&&(b.high()<=54_000_000));}}
    private static Port p(int i,String b){return new Port("ANT "+(i+1),3.25+2.25*i,3.35,false,b);}
    private static Port rx(double x){return new Port("RX IN",x,5.15,true,"");}
    static List<Port> ports(String k){return switch(k){
        case "ic_9700"->List.of(p(0,"2 m"),p(1,"70 cm"),p(2,"23 cm"));
        case "ic_7100","ft_991a"->List.of(p(0,"HF+6"),new Port("V/U",5.5,3.35,false,"VU"));
        case "ic_7760","ts_990s"->List.of(p(0,""),p(1,""),p(2,""),p(3,""),rx(3.25));
        case "ic_7610","ts_890s","ic_7300mk2"->k.equals("ic_7300mk2")?List.of(p(0,""),rx(8)):List.of(p(0,""),p(1,""),rx(8));
        case "ftdx101d"->List.of(p(0,""),p(1,""),p(2,""));
        case "ts_590sg"->List.of(p(0,""),p(1,""));
        case "repeater"->List.of(new Port("TX",3.25,3.35,false,"VU"),new Port("RX",5.5,3.35,true,"VU"));
        case "ic_905"->List.of(new Port("远端 RF 单元",10.2,3.35,false,""));
        default->List.of(p(0,""));
    };}
    static int free(String k,List<Band> bands,Set<Integer> occupied,int count){
        var ports=ports(k);if(count>=ports.size())return -1;
        for(boolean tx:new boolean[]{true,false})for(Band b:bands)for(int i=0;i<ports.size();i++)
            if(!occupied.contains(i)&&accepts(k,i,b,tx))return i;
        return -1;
    }
    static boolean accepts(String k,int port,Band b,boolean tx){var a=ports(k);if(port<0||port>=a.size()||b==null)return false;var p=a.get(port);if(k.equals("repeater")&&!tx&&!p.rxOnly||tx&&p.rxOnly)return false;return p.band.equals("VU")?Set.of("2 m","70 cm").contains(b.name()):p.accepts(b,tx);}
}
