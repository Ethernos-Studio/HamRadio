package radio;

import java.util.*;
import static radio.RadioCatalog.Mode.*;
import radio.RadioCatalog.*;

final class AddedModels {
    static final Set<Mode> FM=Set.of(Mode.FM,NFM), C4=Set.of(Mode.FM,NFM,C4FM), DS=Set.of(Mode.FM,NFM,DSTAR,APRS), HF=Set.of(AM,USB,LSB,Mode.FM,NFM,CW,FT8), ALL=Set.of(AM,USB,LSB,Mode.FM,NFM,CW,FT8,DSTAR);
    static final String DATA="""
        ic_t10|Icom|IC-T10|h|VU|fm|.5,2.5,5|ft_65r
        ic_v86|Icom|IC-V86|h|V|fm|.5,2.5,5.5,7|ft_60r
        ic_u86|Icom|IC-U86|h|U|fm|.5,2,4,5.5|ft_60r
        ic_705|Icom|IC-705|b|H6VU|all|.5,2,5,10|ic_7300
        ic_7100|Icom|IC-7100|b|H6VU|all|2,5,25,35,50,100|ic_7300
        ic_718|Icom|IC-718|b|H|hf|2,10,25,50,100|ts_590sg
        ic_7300mk2|Icom|IC-7300MK2|b|H6|hf|2,10,25,50,100|ic_7300
        ic_905|Icom|IC-905|b|VULM|all|1,2,5,10|ic_9700
        ft5dr|Yaesu|FT5DR|h|VU|c4|.3,1,2.5,5|ft_70dr
        ft_4xr|Yaesu|FT-4XR|h|VU|fm|.5,2.5,5|ft_65r
        ft_25r|Yaesu|FT-25R|h|V|fm|.5,2.5,5|ft_65r
        ft_2980r|Yaesu|FT-2980R|b|V|fm|5,10,30,80|ic_2730a
        ftm_300dr|Yaesu|FTM-300DR|b|VU|c4|5,25,50|ic_2730a
        ftdx10|Yaesu|FTDX10|b|H6|hf|5,25,50,100|ft_710
        ftdx101d|Yaesu|FTDX101D|b|H6|hf|5,25,50,100|ft_991a
        th_d74a|Kenwood|TH-D74A|h|VTU|ds|.05,.5,2,5|th_d75a
        tm_v71a|Kenwood|TM-V71A|b|VU|fm|5,10,50|ic_2730a
        tm_d710ga|Kenwood|TM-D710GA|b|VU|fma|5,10,50|ic_2730a
        ts_890s|Kenwood|TS-890S|b|H6|hf|5,25,50,100|ts_590sg
        ts_990s|Kenwood|TS-990S|b|H6|hf|5,25,50,100,200|ts_590sg
        ic_7760|Icom|IC-7760|b|H6|hf|5,25,50,100,200|ic_7610
        ftm_500dr|Yaesu|FTM-500DR|b|VU|c4|5,25,50|ic_2730a
        th_d72a|Kenwood|TH-D72A|h|VU|fma|.05,.5,5|th_d75a
        repeater|Yaesu|DR-2X|b|VU|fm|5,20,50|ic_2730a
        """;
    static List<Model> include(List<Model> old){
        var models=new ArrayList<>(old);
        for(String line:DATA.strip().split("\\R")){
            String[] v=line.strip().split("\\|"); Set<Mode> modes=switch(v[5]){case "c4"->C4;case "ds"->DS;case "hf"->HF;case "all"->ALL;case "fma"->Set.of(Mode.FM,NFM,APRS);default->FM;};
            models.add(new Model(v[0],v[1],v[2],v[3].equals("h"),Arrays.stream(v[6].split(",")).mapToDouble(Double::parseDouble).toArray(),modes,v[4]));
        }return List.copyOf(models);
    }
}
