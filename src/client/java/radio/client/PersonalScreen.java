package radio.client;

import com.google.gson.*;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

final class PersonalScreen extends Screen {
    private JsonObject data;
    private int page;
    private final IonosphereView ionosphere=new IonosphereView();
    private long clockOffset, visualTick;
    private int left,top,w,h,scroll;
    private int heartbeat;
    private static final DateTimeFormatter UTC=DateTimeFormatter.ofPattern("MM-dd HH:mm:ss 'UTC'",Locale.ROOT).withZone(ZoneOffset.UTC);
    PersonalScreen(JsonObject data){super(Component.translatable("screen.hamradio.personal_panel"));update(data);}
    void update(JsonObject d){
        data=d;
        var level=net.minecraft.client.Minecraft.getInstance().level;
        if(level!=null&&d.has("ionoClock"))clockOffset=num("ionoClock")-level.getDefaultClockTime();
    }
    @Override protected void init(){
        clearWidgets();w=Math.min(414,width-14);h=Math.min(298,height-12);left=(width-w)/2;top=(height-h)/2;
        button("空间天气",10,27,56,()->openPage(0));
        button("追星",69,27,46,()->openPage(1));
        button("电离层",118,27,56,()->openPage(2));
        button("HF 预测",177,27,62,()->openPage(3));button("×",w-27,6,19,this::onClose);
        if(page==2)sampleIonosphere();
        if(page==1){button("下一颗",10,50,61,()->{JsonArray a=data.getAsJsonArray("catalog");for(int i=0;i<a.size();i++)if(a.get(i).getAsJsonObject().get("id").getAsInt()==num("view")){send("sat_browse",a.get((i+1)%a.size()).getAsJsonObject().get("id").getAsInt());scroll=0;break;}});
            button("追踪",77,50,50,()->send("sat_select",num("view")));button("取消追踪",133,50,72,()->send("sat_cancel",0));}
    }
    private void openPage(int page){this.page=page;scroll=0;init();}
    private void send(String s,long value){HamClient.send(s,Long.toString(value));}
    private void button(String text,int x,int y,int bw,Runnable r){addRenderableWidget(Button.builder(Component.literal(text),b->r.run()).bounds(left+x,top+y,bw,16).build());}
    private long num(String k){return data.has(k)?data.get(k).getAsLong():0;}
    private void text(GuiGraphicsExtractor g,String s,int x,int y){g.text(font,font.plainSubstrByWidth(s,w-x-9),left+x,top+y,0xff161615,false);}
    @Override public void tick(){if(++heartbeat%20==0)send("sat_heartbeat",0);if(page==2)sampleIonosphere();}
    private void sampleIonosphere(){
        var level=net.minecraft.client.Minecraft.getInstance().level;
        if(level==null)return;
        visualTick=level.getGameTime();
        ionosphere.update(level.getDefaultClockTime()+clockOffset,visualTick,data.get("lat").getAsDouble(),data.get("lon").getAsDouble(),data.has("ionoScale")?data.get("ionoScale").getAsDouble():25,w-16,h-76);
    }
    private void forecast(GuiGraphicsExtractor g){
        if(!data.has("hf")){text(g,"服务端未提供 HF 预测数据。",11,64);return;}
        var hf=data.getAsJsonObject("hf");
        boolean live=!hf.get("source").getAsString().equals("model");
        text(g,String.format(Locale.ROOT,"SFI %.0f   Kp %.0f   %s",hf.get("sfi").getAsDouble(),hf.get("kp").getAsDouble(),live?"NOAA SWPC 现实指数":"离线模型"),11,64);
        text(g,String.format(Locale.ROOT,"MUF(3000 km) %.1f MHz   LUF %.1f MHz   吸收 %.1f dB   foF2 %.2f MHz",
            hf.get("muf").getAsDouble(),hf.get("luf").getAsDouble(),hf.get("absorption").getAsDouble(),hf.get("foF2").getAsDouble()),11,77);
        text(g,hf.get("note").getAsString(),11,90);
        text(g,"波段      状态        余量",11,105);
        var bands=hf.getAsJsonArray("bands");int col=0,row=0;
        for(int i=0;i<bands.size();i++){
            var b=bands.get(i).getAsJsonObject();int x=col==0?11:w/2+2,y=117+row*12;
            text(g,b.get("name").getAsString(),x,y);
            text(g,b.get("state").getAsString(),x+62,y);
            text(g,String.format(Locale.ROOT,"%+.1f dB",b.get("marginDb").getAsDouble()),x+108,y);
            if(++row>=8){row=0;col++;}
        }
        text(g,"余量为该波段中心频率相对 MUF 的余裕；视距波段不看 MUF。",11,h-13);
    }
    @Override public boolean isPauseScreen(){return false;}
    @Override public void onClose(){send("sat_close",0);super.onClose();}
    @Override public boolean mouseScrolled(double x,double y,double a,double b){if(page!=1||b==0)return super.mouseScrolled(x,y,a,b);scroll=Math.clamp(scroll+(b<0?1:-1),0,Math.max(0,data.getAsJsonArray("passes").size()-Math.max(1,(h-143)/13)));return true;}
    @Override public void extractBackground(GuiGraphicsExtractor g,int a,int b,float t){g.fill(0,0,width,height,0x78000000);}
    @Override public void extractRenderState(GuiGraphicsExtractor g,int a,int b,float t){
        g.fill(left,top,left+w,top+h,0xff252626);g.fill(left+5,top+5,left+w-5,top+h-5,0xffcbc6b7);text(g,getTitle().getString(),11,11);
        if(page==2){
            ionosphere.draw(g,left+8,top+49,w-16,h-76);
            text(g,"示意比例  橙色为流星余迹（投影）",11,h-25);
            var state=ionosphere.conditions();
            text(g,String.format(Locale.ROOT,"D 吸收 %.1f dB  foE %.1f  foF1 %s  foF2 %.1f MHz",state.absorption(),
                state.layer(radio.SpaceWeather.Region.E).criticalMHz(),state.layer(radio.SpaceWeather.Region.F1).criticalMHz()==0?"—":String.format(Locale.ROOT,"%.1f",state.layer(radio.SpaceWeather.Region.F1).criticalMHz()),state.criticalMHz()),11,h-13);
        }else if(page==3){
            forecast(g);
        }else if(page==0){
            text(g,"当前事件："+data.get("events").getAsString(),11,64);
            text(g,data.get("ionosphere").getAsString(),11,84);
            if(data.has("meteorEvent"))text(g,"当前流星活动："+data.get("meteorEvent").getAsString(),11,104);
            text(g,"副手持个人面板，主手持手台，打开《追星》选择卫星。",11,125);
        }
        else{
            JsonObject s=null;for(JsonElement e:data.getAsJsonArray("catalog")){var j=e.getAsJsonObject();if(j.get("id").getAsInt()==num("view"))s=j;}
            if(s!=null){text(g,s.get("name").getAsString()+(num("view")==num("selected")?"  [追踪中]":""),11,71);
                long up=s.get("up").getAsLong(),down=s.get("down").getAsLong();int half=s.get("width").getAsInt();
                if(half>0){text(g,String.format(Locale.ROOT,"↑ %.3f–%.3f / ↓ %.3f–%.3f MHz",(up-half)/1e6,(up+half)/1e6,(down-half)/1e6,(down+half)/1e6),11,83);}
                else text(g,String.format(Locale.ROOT,"上行 %.5f  下行 %.5f MHz",up/1e6,down/1e6),11,83);
                text(g,s.get("note").getAsString(),11,95);}
            String sample=data.get("sample").getAsBoolean()?"示例站":"观测点";text(g,String.format(Locale.ROOT,"%s %.2f°, %.2f°  轨道 %s",sample,data.get("lat").getAsDouble(),data.get("lon").getAsDouble(),num("epoch")==0?"无":UTC.format(Instant.ofEpochSecond(num("epoch")))),11,107);
            if(data.has("look")&&!data.get("look").isJsonNull()){var q=data.getAsJsonObject("look");text(g,String.format(Locale.ROOT,"方位 %.1f°  仰角 %+.1f°",q.get("az").getAsDouble(),q.get("el").getAsDouble()),11,119);}else text(g,"公开轨道数据缺失或已过期；追踪暂停。",11,119);
            text(g,"过境（滚轮查看）  峰值仰角  升起倒计时",11,131);var list=data.getAsJsonArray("passes");int page=Math.max(1,(h-148)/13);scroll=Math.min(scroll,Math.max(0,list.size()-page));
            for(int i=scroll;i<Math.min(list.size(),scroll+page);i++){var p=list.get(i).getAsJsonObject();long rise=p.get("rise").getAsLong(),dt=Math.max(0,rise-num("now"));text(g,String.format(Locale.ROOT,"%02d  %s    %.1f°    %s",i+1,UTC.format(Instant.ofEpochSecond(rise)),p.get("max").getAsDouble(),dt==0?"已升起":dt/3600+"h "+dt%3600/60+"m "+dt%60+"s"),11,144+(i-scroll)*13);}
        }super.extractRenderState(g,a,b,t);
    }
}
