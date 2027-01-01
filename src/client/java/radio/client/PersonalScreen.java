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
import radio.EmeLink;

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
        String[] tabs={"空间天气","追星","电离层","HF 预测","月球 EME"};
        int gap=3,pw=Math.max(36,Math.min(72,(w-20-4*gap)/5));
        for(int i=0;i<tabs.length;i++){final int k=i;button((page==i?"• ":"")+tabs[i],10+i*(pw+gap),27,pw,()->openPage(k));}
        button("×",w-27,6,19,this::onClose);
        if(page==2)sampleIonosphere();
        if(page==4){button("月面 HUD 金框："+(ClientPrefs.showMoonMarker?"开":"关"),10,50,128,()->{ClientPrefs.setMoonMarker(!ClientPrefs.showMoonMarker);init();});}
        if(page==1){button("下一颗",10,50,61,()->{JsonArray a=data.getAsJsonArray("catalog");for(int i=0;i<a.size();i++)if(a.get(i).getAsJsonObject().get("id").getAsInt()==num("view")){send("sat_browse",a.get((i+1)%a.size()).getAsJsonObject().get("id").getAsInt());scroll=0;break;}});
            button("追踪",77,50,50,()->send("sat_select",num("view")));button("取消追踪",133,50,72,()->send("sat_cancel",0));button("自动选频补偿:"+(data.has("satAuto")&&data.get("satAuto").getAsBoolean()?"开":"关"),Math.min(210,w-136),50,Math.max(110,w-220),()->send("sat_doppler_panel",0));}
    }
    private void openPage(int page){this.page=page;scroll=0;init();}
    private void send(String s,long value){HamClient.send(s,Long.toString(value));}
    private void button(String text,int x,int y,int bw,Runnable r){bw=Math.min(bw,w-x-2);if(bw<=0||x>=w-4||y>=h-4||y<0)return;addRenderableWidget(Button.builder(Component.literal(text),b->r.run()).bounds(left+x,top+y,Math.min(bw,w-4-x),16).build());}
    private long num(String k){return data.has(k)?data.get(k).getAsLong():0;}
    private void text(GuiGraphicsExtractor g,String s,int x,int y){g.text(font,font.plainSubstrByWidth(s,w-x-9),left+x,top+y,0xff161615,false);}
    private void cell(GuiGraphicsExtractor g,String s,int x,int y,int maxW){
        String t=font.plainSubstrByWidth(s,Math.max(8,maxW));
        if(!t.equals(s)&&!t.isEmpty())t=font.plainSubstrByWidth(s,Math.max(8,maxW-font.width("…")))+"…";
        g.text(font,t,left+x,top+y,0xff161615,false);
    }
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
        text(g,"波段",11,105);text(g,"状态",11+72,105);text(g,"余量",11+116,105);
        var bands=hf.getAsJsonArray("bands");int col=0,row=0;
        for(int i=0;i<bands.size();i++){
            var b=bands.get(i).getAsJsonObject();int x=col==0?11:w/2+2,y=117+row*12;
            cell(g,b.get("name").getAsString(),x,y,68);
            cell(g,b.get("state").getAsString(),x+72,y,44);
            text(g,String.format(Locale.ROOT,"%+.1f dB",b.get("marginDb").getAsDouble()),x+116,y);
            if(++row>=8){row=0;col++;}
        }
        text(g,"余量为该波段中心频率相对 MUF 的余裕；视距波段不看 MUF。",11,h-13);
    }
    private void moonPage(GuiGraphicsExtractor g){
        var mc=net.minecraft.client.Minecraft.getInstance();
        if(mc.level==null||mc.player==null){text(g,"世界未加载。",11,76);return;}
        var ms=EmeLink.moonState(mc.level,mc.player.blockPosition());
        if(ms==null){text(g,"月面反射（EME）仅支持主世界。",11,76);text(g,"当前维度不是主世界或不具备天空光照。",11,92);return;}
        double raw=EmeLink.dopplerShiftHz(144_360_000L,EmeLink.rangeRateMps(ms.angleDeg(),ms.omegaRadS(),mc.player.position(),20),EmeLink.rangeRateMps(ms.angleDeg(),ms.omegaRadS(),mc.player.position(),20));
        text(g,String.format(Locale.ROOT,"月相：%s（照亮 %.0f%%）  月亮仰角 %.1f°  %s",EmeLink.PHASE_NAMES[ms.phaseIndex()],ms.illumination()*100,ms.el(),ms.el()>2?"可用于反射":"仰角过低"),11,74);
        text(g,String.format(Locale.ROOT,"月亮方向：方位 %.1f°（0° 北 / 90° 东）  仰角 %.1f°  单位向量 (%.2f, %.2f, %.2f)",ms.az(),ms.el(),ms.dir().x,ms.dir().y,ms.dir().z),11,89);
        text(g,String.format(Locale.ROOT,"双程延迟 %.2f 秒（约 %d tick）  2 m 当前未补偿多普勒估算 %+.1f Hz（自动补偿后残余约 %.1f Hz）",2*384_400_000.0/EmeLink.C_LIGHT,(int)Math.round(2*384_400_000.0/EmeLink.C_LIGHT*20),raw,raw*0.02),11,104);
        text(g,"常用 EME 频率提示（仅参考不锁频，遵守本地波段规划）：2 m 144.360 MHz  FT8；70 cm 432.174 MHz FT8。",11,121);
        text(g,"1. 指向：新款固定八木右键「对月指向」；云台款右键「对月跟踪」或电台「云台操控 → 月球跟踪」。",11,139);
        text(g,"2. 极化：默认 RHCP；V/H 线极化会受法拉第旋转影响出现深衰落，圆极化反向相差约 21 dB。",11,154);
        text(g,"3. 接收：静噪 SQL 调 0，FT8 请开多普勒自动补偿（默认开启）；CW/语音也可听到 2.56 秒后自听回波。",11,169);
        text(g,"4. 链路能力（主世界、晴朗无遮挡、对准月亮）：2 m 2×2 稳 FT8、2×4 可窄带 CW；70 cm 2×4 + IC-9700 可 FT8。",11,184);
        text(g,"提示：屏幕里看到的金色「月面 EME」框就是游戏天球月亮方向，可用天空视角核对指向；馈线越短损耗越小。",11,204);
        text(g,"FT8 支持机型（2 m / 70 cm 等非微波段）：IC-9700、FT-991A、IC-705、IC-7100、IC-905 等带 FT8 的电台。",11,222);
    }
    @Override public boolean isPauseScreen(){return false;}
    @Override public void onClose(){send("sat_close",0);super.onClose();}
    @Override public boolean mouseScrolled(double x,double y,double a,double b){if(page!=1||b==0)return super.mouseScrolled(x,y,a,b);scroll=Math.clamp(scroll+(b<0?1:-1),0,Math.max(0,data.getAsJsonArray("passes").size()-Math.max(1,(h-143)/13)));return true;}
    @Override public void extractBackground(GuiGraphicsExtractor g,int a,int b,float t){g.fill(0,0,width,height,0x78000000);}
    @Override public void extractRenderState(GuiGraphicsExtractor g,int a,int b,float t){
        g.fill(left,top,left+w,top+h,0xff252626);g.fill(left+5,top+5,left+w-5,top+h-5,0xffcbc6b7);text(g,getTitle().getString(),11,11);
        if(page==4){
            moonPage(g);
        }else if(page==2){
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
            text(g,"副手持个人面板，主手持手台，打开《追星》选择卫星；追踪时自动选好上下行频率并补偿多普勒。",11,125);
        }
        else{
            JsonObject s=null;for(JsonElement e:data.getAsJsonArray("catalog")){var j=e.getAsJsonObject();if(j.get("id").getAsInt()==num("view"))s=j;}
            if(s!=null){text(g,s.get("name").getAsString()+(num("view")==num("selected")?"  [追踪中]":""),11,71);
                long up=s.get("up").getAsLong(),down=s.get("down").getAsLong();int half=s.get("width").getAsInt();
                if(half>0){text(g,String.format(Locale.ROOT,"↑ %.3f–%.3f / ↓ %.3f–%.3f MHz",(up-half)/1e6,(up+half)/1e6,(down-half)/1e6,(down+half)/1e6),11,83);}
                else text(g,String.format(Locale.ROOT,"上行 %.5f  下行 %.5f MHz",up/1e6,down/1e6),11,83);
                text(g,s.get("note").getAsString(),11,95);}
            String sample=data.get("sample").getAsBoolean()?"示例站":"观测点";text(g,String.format(Locale.ROOT,"%s %.2f°, %.2f°  轨道 %s",sample,data.get("lat").getAsDouble(),data.get("lon").getAsDouble(),num("epoch")==0?"无":UTC.format(Instant.ofEpochSecond(num("epoch")))),11,107);
            if(data.has("look")&&!data.get("look").isJsonNull()){var q=data.getAsJsonObject("look");text(g,String.format(Locale.ROOT,"方位 %.1f° 仰角 %+.1f° 多普勒 %+.2fkHz %s",q.get("az").getAsDouble(),q.get("el").getAsDouble(),data.has("satRxDopplerHz")?data.get("satRxDopplerHz").getAsDouble()/1000.0:0.0,data.has("satAuto")&&data.get("satAuto").getAsBoolean()?"CAT开":"手动"),11,119);}else text(g,"公开轨道数据缺失或已过期；追踪暂停。",11,119);
            text(g,"过境（滚轮查看）  峰值仰角  升起倒计时",11,131);var list=data.getAsJsonArray("passes");int page=Math.max(1,(h-148)/13);scroll=Math.min(scroll,Math.max(0,list.size()-page));
            for(int i=scroll;i<Math.min(list.size(),scroll+page);i++){var p=list.get(i).getAsJsonObject();long rise=p.get("rise").getAsLong(),dt=Math.max(0,rise-num("now"));text(g,String.format(Locale.ROOT,"%02d  %s    %.1f°    %s",i+1,UTC.format(Instant.ofEpochSecond(rise)),p.get("max").getAsDouble(),dt==0?"已升起":dt/3600+"h "+dt%3600/60+"m "+dt%60+"s"),11,144+(i-scroll)*13);}
        }super.extractRenderState(g,a,b,t);
    }
}
