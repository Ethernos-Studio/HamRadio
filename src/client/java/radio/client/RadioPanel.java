package radio.client;

import com.google.gson.*;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import radio.RadioCatalog.Mode;
import radio.Spectrum;
import java.math.BigDecimal;
import java.util.*;

final class RadioPanel extends Screen {
    private JsonObject data;
    private EditBox input,gridInput;
    private String gridDraft,gridSent;
    private int gridDelay,gridAck;
    private int tab, left, top, w,h, viewOffset, operation;
    private boolean lastRadio;
    private String ftOwn="",ftPeer="",ftReport="",ftDxGrid="",ftNotice="";
    private int ftSelected,sstvMode;
    private boolean listenSstv;
    private String sstvFile="", sstvDirDraft;
    private int sstvRxMode=-1;
    private long previousRow=-1, spectrumCenter=Long.MIN_VALUE;
    private final NeedleMeter needle=new NeedleMeter();
    private boolean peakMeter=ClientPrefs.peakMeter,wideSpectrum=ClientPrefs.wideSpectrum;
    private net.minecraft.client.renderer.texture.DynamicTexture waterfallTex;
    private static final net.minecraft.resources.Identifier WF_TEX_ID=radio.HamRadio.id("panel_waterfall");
    private boolean waterfallDirty=true;
    private long lastFftStamp=Long.MIN_VALUE;
    private String spectrumMode="";
    private String cachedScaleLabel="";
    private long cachedRbws=Long.MIN_VALUE;
    private int lastOptSig=-1;
    private int toneMenu,toneScroll;
    private static final int TONE_COLS=5,TONE_HEAD=66,TONE_TOP=86,TONE_ROW=12;
    private static final double[] CTCSS={67.0,69.3,71.9,74.4,77.0,79.7,82.5,85.4,88.5,91.5,94.8,97.4,100.0,103.5,107.2,110.9,114.8,118.8,123.0,127.3,131.8,136.5,141.3,146.2,151.4,156.7,159.8,162.2,165.5,167.9,171.3,173.8,177.3,179.9,183.5,186.2,189.9,192.8,196.6,199.5,203.5,206.5,210.7,218.1,225.7,229.1,233.6,241.8,250.3,254.1};
    private static final int[] DCS={23,25,26,31,32,36,43,47,51,53,54,65,71,72,73,74,114,115,116,122,125,131,132,134,143,145,152,155,156,162,165,172,174,205,212,223,225,226,243,244,245,246,251,252,255,261,263,265,266,271,274,306,311,315,325,331,332,343,346,351,356,364,365,371,411,412,413,423,431,432,445,446,452,454,455,462,464,465,466,503,506,516,523,526,532,546,565,606,612,624,627,631,632,654,662,664,703,712,723,731,732,734,743,754};
    private long noiseHighlightUntil;
    private JsonObject noiseInfo(){return data.has("noiseInfo")?data.getAsJsonObject("noiseInfo"):new JsonObject();}
    private String noiseKey(String key){var n=noiseInfo();return n.has(key)?n.get(key).getAsString():"";}
    boolean carrierOnly(){return str("mode").equals("DSTAR")||str("mode").equals("C4FM");}
    private String noiseLabel(String key){return switch(key){case "quiet"->"安静";case "rural"->"乡村";case "suburban"->"郊区";case "urban"->"城区";case "auto"->"自动";default->"—";};}
    private static final List<String> NOISE_OPTIONS=List.of("quiet","rural","suburban","urban","auto");
    private void noiseLine(GuiGraphicsExtractor g,int y){
        if(!noiseInfo().has("floor"))return;
        String label=String.format(Locale.ROOT,"噪声环境：%s  本底 %.1f dBm%s",noiseLabel(noiseKey("environment")),noiseInfo().get("floor").getAsDouble(),Boolean.parseBoolean(noiseKey("legacy"))?"（旧模型）":"");
        if(w>=352&&noiseInfo().has("snrDelta")&&!Boolean.parseBoolean(noiseKey("legacy")))
            label+=String.format(Locale.ROOT,"  SNR 相对旧版 %+.1f dB",noiseInfo().get("snrDelta").getAsDouble());
        text(g,label,8,y,System.nanoTime()<noiseHighlightUntil?0xffffcc62:0xffa3d9e6);
    }
    boolean showSpectrum(){return spectrumViewOpen();}
    boolean spectrumViewOpen(){return radio()&&tab==0&&bool("powered");}
    private void clearWaterfall(){for(var r:waterfall)Arrays.fill(r,0);previousRow=-1;waterfallDirty=true;}
    private final double[][] waterfall=new double[21][100];
    RadioPanel(JsonObject d){super(Component.literal("空中联络"));data=d;lastRadio=radio();}
    boolean radio(){return str("kind").equals("radio");}
    boolean sstvTxReady(){return radio()&&bool("txReady")&&bool("valid")&&analog(str("mode"));}
    boolean sstvRx(){return radio()&&bool("valid")&&bool("powered")&&listenSstv;}
    int sstvRxMode(){return sstvRxMode;}
    private static boolean analog(String m){return Set.of("USB","LSB","AM","FM","NFM").contains(m);}
    @Override public boolean keyPressed(net.minecraft.client.input.KeyEvent event){return HamClient.cwEvent(event,true)||super.keyPressed(event);}
    @Override public boolean keyReleased(net.minecraft.client.input.KeyEvent event){return HamClient.cwEvent(event,false)||super.keyReleased(event);}
    boolean isVoiceMode(){try{return Mode.valueOf(str("mode")).voice();}catch(IllegalArgumentException e){return false;}}
    boolean canKey(){return radio()&&bool("txReady")&&bool("valid")&&!ft8()&&(input==null||!input.isFocused())&&(gridInput==null||!gridInput.isFocused());}
    String str(String k){return data.has(k)?data.get(k).getAsString():"";}
    long frequency(String k){return data.has(k)?data.get(k).getAsLong():0;}
    int num(String k){return data.has(k)?data.get(k).getAsInt():0;}
    double real(String k){return data.has(k)?data.get(k).getAsDouble():0;}
    boolean bool(String k){return data.has(k)&&data.get(k).getAsBoolean();}
    List<String> list(String k){if(!data.has(k))return List.of();var n=new ArrayList<String>();data.getAsJsonArray(k).forEach(x->n.add(x.getAsString()));return n;}
    void update(JsonObject j){
        String previousEnv=noiseKey("environment"),previousPolicy=noiseKey("policy");
        boolean old=ft8(),aprs=str("mode").equals("APRS"),wide=bool("aprsWide"),auto=bool("ft8Auto"),rrr=bool("ftRrr"),rot=bool("rotTab"),external=bool("tuner");data=j;
        if(!previousEnv.equals(noiseKey("environment")))noiseHighlightUntil=System.nanoTime()+3_000_000_000L;
        if(num("gridSaved")!=gridAck){
            gridAck=num("gridSaved");
            if(gridDelay==0&&Objects.equals(gridDraft,gridSent)&&!str("gridNotice").equals("invalid")){
                gridDraft=null;
                if(gridInput!=null){gridInput.setResponder(v->{});gridInput.setValue(str("grid"));gridInput.setResponder(this::editGrid);}
            }
        }
        if(gridDraft==null&&gridInput!=null&&!gridInput.getValue().equals(str("grid"))){
            gridInput.setResponder(v->{});gridInput.setValue(str("grid"));gridInput.setResponder(this::editGrid);
        }
        if(tab==6&&!bool("rotTab"))tab=0;
        int optSig=num("rfGain")*17+num("micGain")*31+num("cwPitch")*7+(bool("filterNarrow")?1:0)*997+(bool("tot")?1:0)*1999+(int)(real("droop")*10)+num("polarMode")*4093+(bool("emeDopplerAuto")?1:0)*65537;
        boolean optChanged=optSig!=lastOptSig;lastOptSig=optSig;
        if(optChanged||lastRadio!=radio()||old!=ft8()||aprs!=str("mode").equals("APRS")||tab==3&&wide!=bool("aprsWide")||tab==1&&!previousPolicy.equals(noiseKey("policy"))||rot!=bool("rotTab")||external!=bool("tuner")&&tab==1||(ft8()&&(auto!=bool("ft8Auto")||rrr!=bool("ftRrr")))){lastRadio=radio();rebuild();}
    }
    @Override protected void init(){listenSstv=SstvClient.rxWanted;rebuild();}
    private void rebuild(){
        clearWidgets();input=null;gridInput=null; w=Math.min(width-12,470);h=Math.min(height-10,285);left=(width-w)/2;top=(height-h)/2;
        button("×",w-22,4,17,16,this::onClose);
        if(str("kind").equals("repeater")){
            field("输入频率（MHz）或 CTCSS（Hz）",8,71,w-16,20);
            int col=(w-16)/5;button("上行",8,99,col-2,18,()->freq("frequency"));button("下行",8+col,99,col-2,18,()->freq("downlink"));
            button("波段",8+2*col,99,col-2,18,()->cycle("bands","band"));button("CTCSS",8+3*col,99,col-2,18,()->{try{int n=new BigDecimal(input.getValue().trim()).movePointRight(1).intValueExact();if(n==0||n>=670&&n<=2541)send("tone",n==0?"0":Integer.toString(n+2000));}catch(RuntimeException ignored){}});button("功率",8+4*col,99,col-2,18,()->send("power",""));return;
        }
        if(!radio()){
            if(bool("owner"))button("切换公开权限",8,42,88,18,()->send("shared",""));
            button("电源",100,42,50,18,()->send("toggle",""));
            if(!list("bands").isEmpty()){
                button("下一波段",154,42,62,18,()->cycle("bands","band"));

            }
            if(bool("polarSwitch"))button("极化："+str("polarLabel"),224,42,w-232,18,()->send("ant_polar",""));
            if(bool("fixedAim")){
                field("方位 仰角　或　目标 X Y Z",8,82,w-16,65);
                button("应用角度",8,107,82,18,()->send("fixed_angles",input.getValue()));
                button("对准坐标",96,107,82,18,()->send("fixed_target",input.getValue()));
                button("对月指向",184,107,66,18,()->send("fixed_moon",""));
            }else if(bool("rotDevice")){
                button("对月跟踪",8,107,76,18,()->send("rot_moon",""));
                button("停止运动",90,107,66,18,()->send("rot_stop",""));
            }
            if(str("kind").equals("gp")||str("kind").equals("uv_antenna"))button("地网下垂角："+real("droop")+"°",188,107,120,18,()->send("gp_droop",""));
            return;
        }
        String[] tabs={"调谐","电台","信道","报文","SSTV","日志","云台操控"};
        int count=bool("rotTab")?7:6;
        for(int i=0;i<count;i++){
            final int k=i;
            button((tab==i?"• ":"")+tabs[i],8+i*(w-16)/count,47,(w-16)/count-2,17,()->setTab(k));
        }
        if(tab==6){
            String[] labels={"手动","目标坐标","卫星跟踪","月球跟踪"};int section=(w-16)/6;
            for(int i=0;i<labels.length;i++){final int k=i;button((operation==i?"• ":"")+labels[i],8+i*section,66,section-2,17,()->{operation=k;viewOffset=0;rebuild();});}
            button("切换云台",8+4*section,66,section-2,17,()->choose("rotList","rotId","rot_choose"));
            button("停止",8+5*section,66,section-2,17,()->send("rot_stop",""));
            if(operation==0){field("方位 仰角（例如 45 30）",8,139,w-120,54);button("应用角度",w-104,139,96,18,()->send("rot_manual",input.getValue()));}
            if(operation==1){field("目标 X Y Z（游戏坐标）",8,139,w-16,65);button("天波对准",8,161,100,18,()->send("rot_sky",input.getValue()));button("地波对准",112,161,100,18,()->send("rot_ground",input.getValue()));}
            if(operation==2){button("下一颗卫星",8,173,96,18,()->{viewOffset=0;choose("rotSats","rotSat","rot_browse");});button("开始跟踪",110,173,96,18,()->send("rot_track",""));}
            if(operation==3){
                button("对月自动跟踪",8,139,96,18,()->send("rot_moon",""));
                button(bool("emeDopplerAuto")?"多普勒自动补偿：开":"多普勒自动补偿：关",110,139,142,18,()->send("eme_doppler",""));
                if(bool("rotPolarSwitchable"))button("极化："+str("rotPolarLabel"),258,139,w-266,18,()->send("rot_polar",""));
            }
            return;
        }
        if(tab==4){
            int half=(w-26)/2, rx=18+half, side=(half-2)/2;
            field("图片路径或文件名（可拖入窗口）",8,88,half,600);input.setValue(sstvFile);input.setResponder(v->sstvFile=v);
            int halfBtn=(half-3)/2;
            button("导入路径",8,109,halfBtn,17,()->SstvClient.importFile(sstvFile.strip()));
            button("选择图片…",11+halfBtn,109,half-halfBtn-3,17,()->SstvClient.chooseFile());
            button("上一模式",8,129,side-1,17,()->cycleSstv(-1));button("下一模式",8+side,129,half-side,17,()->cycleSstv(1));
            button("开始发射",8,149,side-1,17,()->{if(sstvTxReady())SstvClient.start(sstvMode);else SstvClient.txStatus="请检查供电、天线与调制";});
            button("停止发射",8+side,149,half-side,17,()->{SstvClient.cancel();send("release","");SstvClient.txStatus="已停止";});
            button("收听开关",rx,93,side-1,17,()->{listenSstv=!listenSstv;SstvClient.rxWanted=listenSstv;SstvClient.rxEnabled=listenSstv;});
            button("保存 PNG",rx+side,93,half-side,17,SstvClient::save);
            button("接收模式 ‹",rx,115,side-1,17,()->cycleRx(-1));
            button("接收模式 ›",rx+side,115,half-side,17,()->cycleRx(1));
            int y=Math.max(178,h-38), width=Math.max(28,w-135);
            var dir=addRenderableWidget(new EditBox(font,left+8,top+y,width,17,Component.literal("导出目录")));
            dir.setMaxLength(800);dir.setValue(sstvDirDraft==null?SstvClient.exportDirectory.toString():sstvDirDraft);dir.setResponder(v->sstvDirDraft=v);
            button("应用目录",12+width,y,55,17,()->SstvClient.setDirectory(dir.getValue().strip()));
            button("恢复默认",70+width,y,56,17,()->{SstvClient.setDirectory("");dir.setValue("");dir.setHint(Component.literal("默认导出目录"));sstvDirDraft=null;});
            return;
        }
        int y=h-46, cols=(w-16)/5;
        if(tab==0){
            if(bool("dual"))button("A/B",w-75,h-67,67,16,()->send("ab",""));
            addRenderableWidget(Button.builder(Component.literal(peakMeter?"峰值":"平均"),b->{peakMeter=!peakMeter;b.setMessage(Component.literal(peakMeter?"峰值":"平均"));ClientPrefs.set(wideSpectrum,peakMeter);}).bounds(left+8,top+h-67,40,16).build());
            addRenderableWidget(Button.builder(Component.literal(wideSpectrum?"宽带估算":"基带 FFT"),b->{wideSpectrum=!wideSpectrum;b.setMessage(Component.literal(wideSpectrum?"宽带估算":"基带 FFT"));previousRow=-1;clearWaterfall();ClientPrefs.set(wideSpectrum,peakMeter);}).bounds(left+51,top+h-67,64,16).build());
            button("−",8,y,cols-2,18,()->send("down",""));button("+",8+cols,y,cols-2,18,()->send("up",""));button("波段",8+2*cols,y,cols-2,18,()->cycle("bands","band"));button("步进",8+3*cols,y,cols-2,18,()->send("step",""));button("模式",8+4*cols,y,cols-2,18,()->cycle("modes","mode"));
            field("频率（MHz）",8,h-23,w-80,16);button("设定频率",w-68,h-24,60,18,()->{try{send("frequency",Long.toString(new BigDecimal(input.getValue().trim()).movePointRight(6).longValueExact()));}catch(IllegalArgumentException|ArithmeticException ignored){}});
        }else if(tab==1){
            button("功率档",8,84,cols-2,18,()->send("power",""));button("静噪",8+cols,84,cols-2,18,()->send("sql",""));button("麦克风",8+2*cols,84,cols-2,18,()->{HamClient.setMicrophone(!HamClient.microphone);});
            button("发射监听",8+3*cols,84,cols-2,18,HamClient::toggleMonitor);
            if(str("origin").equals("HAND")){
                button("胶棒",8,107,cols-2,18,()->send("antenna","rubber_duck"));button("便携八木",8+cols,107,cols-2,18,()->send("antenna","portable_yagi"));button("卸下",8+2*cols,107,cols-2,18,()->send("antenna",""));
            }else {
                if(bool("owner"))button("公开权限",8,107,cols-2,18,()->send("shared",""));button("电源",8+cols,107,cols-2,18,()->send("toggle",""));button("天调匹配",8+2*cols,107,cols-2,18,()->send("tune",""));if(bool("tuner"))button("拆下天调",8+3*cols,107,cols-2,18,()->send("uninstall_tuner",""));
            }
            if(h>204){button("尾音切换",8,179,70,17,()->send("tail",""));button("导入尾音",82,179,70,17,()->{if(input!=null)TailImport.send(input.getValue().trim());});}
            if(Boolean.parseBoolean(noiseKey("canSet"))){
                button("噪声："+noiseLabel(noiseKey("policy")),8+4*cols,84,cols-2,18,()->send("noise_env",NOISE_OPTIONS.get((NOISE_OPTIONS.indexOf(noiseKey("policy"))+1)%NOISE_OPTIONS.size())));
            }
            int split=Math.max(92,w/2);
            field("输入呼号或尾音文件名",8,h-23,split-62,80);
            button("呼号",split-51,h-23,45,17,()->send("call",input.getValue().trim()));
            gridInput=ftField(tr("radio.hamradio.grid.hint"),split,h-23,w-split-8,32,gridDraft==null?str("grid"):gridDraft,this::editGrid);
            gridInput.setTooltip(Tooltip.create(Component.translatable("radio.hamradio.grid.hint")));
        }else if(tab==2){
            button("下一信道",8,84,cols-2,18,()->send("memory",""));button("存储",8+cols,84,cols-2,18,()->send("store",""));button("载入",8+2*cols,84,cols-2,18,()->send("recall",""));button(str("mode").equals("APRS")?"分组转发":"中继切换",8+3*cols,84,cols-2,18,()->send("relay",""));
            String rfLabel=switch(num("rfGain")){case 1->"前置放大";case 2->"ATT -12dB";case 3->"ATT -20dB";default->"直通";};
            if(bool("overloadActive"))rfLabel="过载!点此衰减";
            button("射频："+rfLabel,8,148,cols-2,18,()->send("rf_gain",""));
            String fl=switch(str("mode")){case "CW"->bool("filterNarrow")?"250 Hz":"500 Hz";case "USB","LSB"->bool("filterNarrow")?"1.8 kHz":"2.7 kHz";default->"标准带宽";};
            button("滤波："+fl,8+cols,148,cols-2,18,()->send("filter_bw",""));
            button("麦增益："+(num("micGain")==0?"低":num("micGain")==2?"高":"标准"),8+2*cols,148,cols-2,18,()->send("mic_gain",""));
            button("CW 音调 "+num("cwPitch")+" Hz",8+3*cols,148,cols-2,18,()->send("cw_pitch",""));
            button("TOT："+(bool("tot")?"开":"关"),8+4*cols,148,cols-2,18,()->send("tot",""));
            if(toneMenu>0)return;
            if(bool("dual"))button("载入到 B",8+4*cols,84,cols-2,18,()->send("recall_b",""));
            field("频差 kHz（例 -600）",8,h-47,w-16,20);
            button("设频差",8,h-23,cols-2,18,()->{try{send("offset",Integer.toString(new BigDecimal(input.getValue().trim()).movePointRight(3).intValueExact()));}catch(IllegalArgumentException|ArithmeticException ignored){}});
            button("CTCSS ▾",8+cols,h-23,cols-2,18,()->{toneMenu=1;toneScroll=0;rebuild();});
            button("DCS ▾",8+2*cols,h-23,cols-2,18,()->{toneMenu=2;toneScroll=0;rebuild();});
            button("取消亚音",8+3*cols,h-23,cols-2,18,()->send("tone","0"));
        }else if(tab==3){
            if(ft8()){ftButtons();return;}
            field(str("mode").equals("APRS")?"APRS 正文，最多 45 字":"切至 APRS 或 FT8",8,h-48,w-16,120);
            int sendWidth=Math.max(62,cols-2);
            button("发送报文",8,h-23,sendWidth,18,()->send("text",input.getValue().trim()));
            if(str("mode").equals("APRS"))button(bool("aprsWide")?"路径 WIDE1-1 / WIDE2-1":"路径：直发",12+sendWidth,h-23,Math.min(120,w-sendWidth-20),18,()->send("aprs_wide",""));
        }
    }
    @Override public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event,boolean twice){
        if(toneMenu>0&&event.button()==0&&!twice){
            double x=event.x()-left,y=event.y()-top;
            int rows=toneRows(),cell=(w-16)/TONE_COLS;
            if(y<TONE_TOP||y>=TONE_TOP+rows*TONE_ROW||x<8||x>=8+TONE_COLS*cell){toneMenu=0;rebuild();return true;}
            int index=toneScroll*TONE_COLS+(int)((y-TONE_TOP)/TONE_ROW)*TONE_COLS+(int)((x-8)/cell);
            int total=(toneMenu==1?CTCSS.length:DCS.length)+1;
            if(index<total){
                int value=index==0?0:toneMenu==1?2000+(int)Math.round(CTCSS[index-1]*10):1000+DCS[index-1];
                toneMenu=0;rebuild();send("tone",Integer.toString(value));
            }
            return true;
        }
        if(ft8()&&event.button()==0&&!twice){double x=event.x()-left,y=event.y()-top;int half=(w-24)/2;
            if(y>=83&&y<83+11*ftLines()&&(x>=8&&x<8+half||x>=16+half&&x<w-8)){var rows=ftRows(x>=16+half);int n=(int)(y-83)/11+Math.min(viewOffset,Math.max(0,rows.size()-ftLines()));if(n<rows.size()){pickCq(rows.get(n));return true;}}
        }
        return super.mouseClicked(event,twice);
    }
    @Override public boolean mouseScrolled(double x,double y,double horizontal,double vertical){
        if(toneMenu>0&&vertical!=0){
            toneScroll=Math.clamp(toneScroll+(vertical<0?1:-1),0,toneScrollMax());return true;
        }
        if(vertical!=0&&ft8()){viewOffset=Math.clamp(viewOffset+(vertical<0?1:-1),0,Math.max(0,ftRows(false).size()-ftLines()));return true;}
        if(vertical!=0&&tab==6&&operation==2){viewOffset=Math.clamp(viewOffset+(vertical<0?1:-1),0,Math.max(0,list("rotPass").size()-Math.max(1,(h-198)/13)));return true;}
        if(vertical!=0&&(!radio()||tab==1||tab==4)){
            int n=list(radio()&&tab==4?"log":"lines").size();int page=!radio()?Math.max(1,(h-100)/14):tab==1?Math.max(1,(h-202)/14):Math.max(1,(h-95)/14);
            viewOffset=Math.clamp(viewOffset+(vertical<0?1:-1),0,Math.max(0,n-page));return true;
        }return super.mouseScrolled(x,y,horizontal,vertical);
    }
    private void field(String title,int x,int y,int width,int cap){input=addRenderableWidget(new EditBox(font,left+x,top+y,width,18,Component.literal(title)));input.setMaxLength(cap==20?120:cap);input.setHint(Component.literal(title));}
    private void button(String title,int x,int y,int bw,int bh,Runnable r){if(bw>0)addRenderableWidget(Button.builder(Component.literal(title),b->r.run()).bounds(left+x,top+y,bw,bh).build());}
    private void freq(String op){try{send(op,Long.toString(new BigDecimal(input.getValue().trim()).movePointRight(6).longValueExact()));}catch(RuntimeException ignored){}}
    private void send(String op,String val){if(input!=null)input.setFocused(false);HamClient.send(op,val);}
    private void choose(String key,String current,String action){var all=list(key);if(!all.isEmpty())send(action,all.get((all.indexOf(str(current))+1)%all.size()));}
    private void cycle(String values,String k){var arr=list(values);if(arr.isEmpty())return;int position=arr.indexOf(str(k));send(k,arr.get((position+1)%arr.size()));}
    private void editGrid(String value){gridDraft=value;gridDelay=9;}
    @Override public void tick(){if(gridDelay>0&&--gridDelay==0)flushGrid();}
    private void flushGrid(){if(gridDraft!=null&&(gridDelay>0||!Objects.equals(gridDraft,gridSent))){
        gridDelay=0;gridSent=gridDraft;HamClient.send("grid",gridDraft);
    }}
    private void cycleSstv(int direction){if(!SstvClient.active)sstvMode=Math.floorMod(sstvMode+direction,radio.audio.SstvModes.MODES.size());}
    private void cycleRx(int direction){sstvRxMode=Math.floorMod(sstvRxMode+1+direction,radio.audio.SstvModes.MODES.size()+1)-1;}
    private void bar(GuiGraphicsExtractor g,int x,int y,int width,double fraction,int color){
        fill(g,x,y,x+width,y+5,0xff263744);fill(g,x,y,x+(int)(width*Math.clamp(fraction,0,1)),y+5,color);
    }
    private void sstvPreview(GuiGraphicsExtractor g,SstvClient.Preview p,int x,int y,int w,int h){
        if(p==null||h<12)return;
        int stride=Math.max(1,(int)Math.ceil(Math.max(p.height()/(double)h,p.width()/(double)w)));
        for(int j=0;j<p.height();j+=stride)for(int i=0;i<p.width();i+=stride)
            fill(g,x+i/stride,y+j/stride,x+i/stride+1,y+j/stride+1,0xff000000|p.pixels()[j*p.width()+i]);
    }
    private void setTab(int t){flushGrid();tab=t;viewOffset=0;toneMenu=0;rebuild();}
    private static String tr(String key,Object... args){return Component.translatable(key,args).getString();}
    private static String swrText(double n){return n>=99?"过量程":String.format(Locale.ROOT,"%.2f:1",n);}
    @Override public boolean isPauseScreen(){return false;}
    void receiveDroppedImage(java.nio.file.Path path){if(tab!=4)tab=4;viewOffset=0;rebuild();SstvClient.importPath(path);}
    @Override public void onClose(){flushGrid();if(SstvClient.active){send("sstv_hold","on");SstvClient.txStatus="后台继续发射（回到电台界面可停止）";}else send("close","");HamClient.AUDIO.stop();super.onClose();}
    private void releaseWaterfallTexture(){if(waterfallTex!=null){net.minecraft.client.Minecraft.getInstance().getTextureManager().release(WF_TEX_ID);waterfallTex=null;}}
    @Override public void removed(){releaseWaterfallTexture();SstvClient.rxEnabled=SstvClient.rxWanted;CwKeyer.arm(false);HamClient.AUDIO.stop();super.removed();}
    @Override public void extractBackground(GuiGraphicsExtractor g,int mx,int my,float f){g.fill(0,0,width,height,0xaf080e18);}
    void text(GuiGraphicsExtractor g,String value,int x,int y,int color){g.text(font,font.plainSubstrByWidth(value,Math.max(0,w-x-4)),left+x,top+y,color,false);}
    void fill(GuiGraphicsExtractor g,int x,int y,int x2,int y2,int color){if(x2>x&&y2>y)g.fill(left+x,top+y,left+x2,top+y2,color);}
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float f){
        fill(g,0,0,w,h,0xff171f2b);fill(g,0,0,w,3,0xff39a3ba);fill(g,5,22,w-5,40,0xff101824);
        text(g,data.has("titleKey")&&!radio()?Component.translatable(str("titleKey")).getString():str("title"),8,8,0xffc3eefa);
        if(str("kind").equals("repeater")){
            text(g,String.format(Locale.ROOT,"上行 %.5f MHz  下行 %.5f MHz",frequency("hz")/1e6,frequency("tx")/1e6),8,29,0xffa8eabb);
            text(g,"波段 "+str("band")+"  CTCSS "+(num("tone")>=2000?(num("tone")-2000)/10.0+" Hz":"关")+"  "+real("power")+" W",8,50,0xffa8d6de);
            
            super.extractRenderState(g,mx,my,f);return;
        }
        if(!radio()){
            text(g,str("info")+"  "+(bool("on")?"启用":"关闭")+"  "+(bool("shared")?"公开":"仅所有者")+" "+str("facing"),8,27,0xff8ad8b5);
            if(bool("fixedAim")){
                text(g,String.format(Locale.ROOT,"方位 %.1f°　仰角 %+.1f°　%s",real("fixedAz"),real("fixedEl"),bool("integralRod")?"内置避雷":""),8,66,0xffa9dfeb);
            }
            if(bool("polarSwitch")){
                String hint=bool("fixedAim")?"0° 北、90° 东；「对月指向」一次对准月亮，需自行跟踪月升落":"「对月跟踪」自动跟随游戏月亮（月落待机，月升恢复）";
                text(g,hint,8,132,0xffa9dfeb);
                if(data.has("moonUp")&&bool("moonUp"))text(g,String.format(Locale.ROOT,"当前月亮：方位 %.1f°  仰角 %.1f°  %s",real("moonAz"),real("moonEl"),str("moonPhaseName")),8,145,0xffd6c38a);
            }
            if(!bool("fixedAim")&&bool("rotDevice")&&data.has("rotStatus"))text(g,str("rotStatus"),8,145,0xffa8d6de);
            int y=(bool("fixedAim")||bool("rotDevice"))&&bool("polarSwitch")?160:bool("fixedAim")?151:70;for(var s:list("lines").stream().skip(viewOffset).limit(Math.max(0,(h-y-12)/14)).toList()){text(g,s,8,y,0xffd6e4f3);y+=14;}
            super.extractRenderState(g,mx,my,f);return;
        }
        boolean carrierDetected=data.has("meterRx")&&(str("rxMode").equals("DSTAR")||str("rxMode").equals("C4FM"));
        String io=bool("keyed")?"TX":carrierDetected?"RX 载波":HamClient.AUDIO.receiving()||bool("rxTail")?"RX":bool("ready")?"STBY":"OFF";
        String freqs;
        if(bool("dual")){
            String a=String.format(Locale.ROOT,"A %.6f MHz",frequency("hz")/1e6);
            String b=frequency("hzB")>0?String.format(Locale.ROOT,"B %.6f MHz",frequency("hzB")/1e6):"B —";
            freqs=io+"   "+(bool("selB")?a+"   ▶"+b:"▶"+a+"   "+b);
        }else freqs=String.format(Locale.ROOT,"%s   %.6f MHz",io,frequency("activeHz")/1e6);
        text(g,freqs,8,24,bool("keyed")?0xffffa76d:0xff93f2ac);
        text(g,carrierOnly()?str("mode")+"  实验性 · 未实现编解码":"模式 / 调制 "+str("mode")+"  "+str("band")+"  "+real("power")+" W",8,35,0xff9cd3df);
        if((bool("keyed")||HamClient.AUDIO.wanted)&&isVoiceMode()&&!SstvClient.active){
            int start=Math.max(8,w-89);fill(g,start,29,w-8,34,0xff243b49);
            fill(g,start,29,start+(int)((w-8-start)*HamClient.AUDIO.meter),34,HamClient.AUDIO.meter>.88?0xffff8d57:0xff65dbac);
        }
        int cy=68;
        if(tab==0){
            boolean compact=h<217;
            String db=real("dbm")>-159?String.format(Locale.ROOT,"%.1f dBm  SNR %.1f dB",real("dbm"),real("snr")):"无可用信号";
            noiseLine(g,65);
            int dialWidth=Math.min(165,Math.max(118,w*37/100)),y=79,body=Math.max(23,h-163);
            boolean powered=bool("powered"),tx=bool("meterTx")||bool("keyed");
            long rxHz=frequency("rxHz");double rxDbm=data.has("meterRx")?real("meterRx"):Double.NaN;
            needle.draw(g,font,left+8,top+y,dialWidth,Math.min(body,78),powered,tx,rxHz,rxDbm,real("meter"),peakMeter);
            int fx=14+dialWidth;
            if(powered)spectrum(g,fx,y,w-fx-8,body);else{fill(g,fx,y,w-8,y+body,0xff000000);text(g,"无供电",fx+3,y+7,0xffffffff);clearWaterfall();}
            if(!compact)text(g,db+"  步进 "+num("step")+" Hz",8,h-81,0xffa3d9e6);
            if(bool("overloadActive"))text(g,"前端过载！信道页开衰减",w-168,h-81,0xffff6b6b);
            if(w>=328)text(g,(carrierOnly()?"仅载波 ":"按讲 ")+HamClient.PTT.getTranslatedKeyMessage().getString(),121,h-62,0xff768c9e);
        }else if(tab==1){
            text(g,str("info")+"  "+(bool("ready")?"可通联":bool("powered")?"检查天线与调谐":"无电"),8,cy,0xff9adbbd);
            String a=str("antenna");text(g,"天线："+(a.isBlank()?"未接或不可用":Component.translatable((a.equals("rubber_duck")||a.equals("portable_yagi")?"item":"block")+".hamradio."+a).getString())+"  SQL "+num("sql")+"  呼号 "+str("call"),8,134,0xffd6e4f3);
            text(g,"麦克风："+(HamClient.microphone?"允许按键采集":"关闭")+"  "+HamClient.PTT.getTranslatedKeyMessage().getString()+"  耳机监听 "+(HamClient.AUDIO.monitor?"开":"关"),8,149,0xffd6e4f3);
            if(!str("origin").equals("HAND")){
                text(g,"天调："+(real("tunerLimit")>0?(bool("tunerBuiltIn")?"内置":"外置")+" / "+(bool("matched")?"已匹配":"待匹配"):"当前频段无可用天调")+"  "+str("meterState"),8,164,0xffade0bc);
                if(h>=240&&real("meter")>=1)text(g,String.format(Locale.ROOT,"游戏诊断：匹配前 %s / 发射机端 %s  正向 %.1f W / 反射 %.2f W",swrText(real("swr")),swrText(real("meter")),real("fwd"),real("ref")),8,202,0xffafc7d3);
            }
            if(h>204)text(g,"尾音："+switch(num("tail")){case 1->"短鸣";case 2->"上扬";case 3->"下降";case 4->"自定义";default->"关闭";},158,183,0xffade0bc);
            String gridStatus=gridDelay>0?"…":switch(str("gridNotice")){
                case "saved"->tr("radio.hamradio.grid.saved",str("grid"));
                case "invalid"->tr("radio.hamradio.grid.invalid");
                case "cleared"->tr("radio.hamradio.grid.cleared");
                default->tr("radio.hamradio.grid");
            };
            text(g,gridStatus,Math.max(92,w/2),h-35,str("gridNotice").equals("invalid")?0xffff9d88:0xffb5dfd0);
            if(h>=248&&noiseInfo().has("thermal"))text(g,String.format(Locale.ROOT,"外部 %.1f / 热 %.1f / 接收机 %.1f dBm",noiseInfo().get("external").getAsDouble(),noiseInfo().get("thermal").getAsDouble(),noiseInfo().get("receiver").getAsDouble()),8,h-48,0xffa3d9e6);
            int y=216;for(String s:list("lines").stream().skip(viewOffset).limit(Math.max(0,(h-264)/14)).toList()){text(g,s,8,y,0xffafc7d3);y+=14;}
        }else if(tab==2){
            text(g,"信道 #"+num("memory")+"  "+(frequency("memoryHz")==0?"未存储":frequency("memoryHz")+" Hz"),8,cy,0xff9adbbd);
            text(g,"频差 "+num("offset")+" Hz  TX "+frequency("tx")+" Hz  中继 "+(bool("relay")?"开":"关"),8,110,0xffd6e4f3);
            int n=num("tone");text(g,"亚音："+(n>=2000?"CTCSS "+(n-2000)/10.0+" Hz":n>=1000?"DCS "+(n-1000):n==0?"关":"CTCSS "+n/10.0+" Hz"),8,126,0xffd6e4f3);
            if(bool("overloadActive"))text(g,"前端过载失真中：循环「射频」切到 ATT -12dB/-20dB 消除（小功率手台豁免）",8,169,0xffff7d6b);
            else text(g,"射频前级含直通/前置/ATT-12/ATT-20；窄滤波改善底噪；CW 音调=对正载波音高。",8,172,0xffa8d6de);
            text(g,"麦增益过高会触发 ALC 过载与邻道干扰；TOT 开启后连续发射超时自动断发（默认 180 秒）。",8,186,0xffa8d6de);
            if(bool("shortAntennaLoss"))text(g,"硬核天馈开启：短鞭加载线圈损耗生效，天调匹配不等于高效率。",8,200,0xffe6c98a);
            else if(real("paHeat")>.5)text(g,String.format(Locale.ROOT,"PA 热量 %.0f%%（过热保护降额）",real("paHeat")*100),8,200,0xffffa76d);
        }else if(tab==3){
            if(ft8()){ftDisplay(g);super.extractRenderState(g,mx,my,f);return;}
            if(str("mode").equals("APRS")){
                text(g,frequency("hz")==10_147_600?"APRS  300 Bd  AX.25":"APRS  1200 Bd  AX.25",8,cy,0xff9adbbd);
                text(g,"正文附带游戏坐标；仅完整解码的报文进入日志。",8,cy+13,0xff9adbbd);
                int line=cy+28;
                for(String entry:list("log").reversed()){if(line+10>=h-50)break;text(g,entry,8,line,0xffafc7d3);line+=12;}
            }else{
                text(g,"选 APRS 模式使用游戏内分组电台。",8,cy,0xff9adbbd);
                text(g,bool("ft8Supported")?"切至 FT8 模式查看时隙与标准报文。":"当前设备不支持 FT8。",8,cy+13,0xff9adbbd);
            }
        }else if(tab==4){
            int half=(w-26)/2,rx=18+half,y=Math.max(178,h-38);
            var tx=radio.audio.SstvModes.MODES.get(sstvMode);
            text(g,"发射  "+tx.name(),8,69,0xff9adbbd);
            text(g,tx.identifier()+"  "+tx.width()+"×"+tx.height(),8,81,0xffa1d7e6);
            text(g,"接收  "+(listenSstv?"监听已开启":"监听已关闭"),rx,69,0xff9adbbd);
            text(g,sstvRxMode<0?"自动识别（含中途入台）":radio.audio.SstvModes.MODES.get(sstvRxMode).name(),rx,81,0xffa1d7e6);
            text(g,"可把图片拖进本窗口导入；发射中关面板继续发完",8,169,0xff9adbbd);
            text(g,SstvClient.rxStatus,rx,139,0xffd6e4f3);
            bar(g,rx,159,half,SstvClient.rxProgress,0xff57b5d6);bar(g,8,177,half,SstvClient.txProgress,0xff62cb95);
            if(y>201){text(g,SstvClient.txStatus,8,187,0xffe2c68c);sstvPreview(g,SstvClient.inputPreview,8,201,half,y-205);sstvPreview(g,SstvClient.outputPreview,rx,170,half,y-174);}
            text(g,SstvClient.directoryStatus.isBlank()?"输出目录（仅此客户端）":SstvClient.directoryStatus,8,y+21,0xffbbd1df);
        }else if(tab==6){
            if(!data.has("rotId")){text(g,"未找到可操作的云台：用同轴馈线连接电台和云台八木。",8,88,0xffffa76d);}
            else{
                text(g,"云台 "+str("rotPos")+"  "+str("rotBand")+"  "+str("rotStatus"),8,85,0xff9adbbd);
                text(g,String.format(Locale.ROOT,"实际 %.1f° / %.1f°  →  目标 %.1f° / %.1f°",real("rotAz"),real("rotEl"),real("rotWantAz"),real("rotWantEl")),8,102,0xffc3eefa);
                text(g,str("rotLanding"),8,118,0xffa8d6de);
                if(operation==0&&h>175)text(g,"方位 0° 北、90° 东  仰角 −10° 至 95°",8,164,0xffa8d6de);
                if(operation==1)text(g,str("rotDestination").isEmpty()?"天波仅用于短波；地波不使用电离层路径。":"当前目标："+str("rotDestination"),8,184,0xffa8d6de);
                if(operation==3){
                    if(bool("moonUp")){
                        text(g,String.format(Locale.ROOT,"月亮：%s  方位 %.1f°  仰角 %.1f°  %s",str("moonPhaseName"),real("moonAz"),real("moonEl"),real("moonEl")>0?"在地平线上":"在地平线下"),8,166,0xffd6c38a);
                    }else text(g,"当前不在主世界，月面反射与月球跟踪不可用",8,166,0xffffa76d);
                    text(g,"极化 "+(bool("rotPolarSwitchable")?str("rotPolarLabel"):"固定")+"  多普勒自动补偿 "+(bool("emeDopplerAuto")?"开（残余约2%）":"关（需手动调频）"),8,182,0xffc3eefa);
                    text(g,"月落待机、月升自动恢复；接收 EME 信号建议 SQL=0、极化 RHCP，回波延迟约 2.56 秒。",8,198,0xffa8d6de);
                }
                if(operation==2){
                    text(g,str("rotSatName")+(num("rotActive")==num("rotSat")?"  跟踪中":""),8,132,0xff9adbbd);
                    text(g,str("rotSatFreq"),8,145,0xffc3eefa);text(g,str("rotSatLook"),8,158,0xffc3eefa);
                    int y=198;for(String line:list("rotPass").stream().skip(viewOffset).limit(Math.max(0,(h-198)/13)).toList()){text(g,line,8,y,0xffa8d6de);y+=13;}
                }
            }
        }else{
            int y=cy;for(String s:list("log").reversed().stream().skip(viewOffset).limit(Math.max(0,(h-95)/14)).toList()){text(g,s,8,y,0xffd6e4f3);y+=14;}
        }
        super.extractRenderState(g,mx,my,f);
        if(toneMenu>0&&tab==2)toneMenuDraw(g);
    }
    private int toneRows(){return Math.max(3,(h-TONE_TOP-8)/TONE_ROW);}
    private int toneScrollMax(){int total=(toneMenu==1?CTCSS.length:DCS.length)+1;return Math.max(0,(total+TONE_COLS-1)/TONE_COLS-toneRows());}
    private int toneIndex(){
        int n=num("tone");if(n==0)return 0;
        if(n>=2000){double hz=n/10.0;for(int i=0;i<CTCSS.length;i++)if(Math.abs(CTCSS[i]-hz)<0.05)return i+1;return 0;}
        if(n>=1000){for(int i=0;i<DCS.length;i++)if(DCS[i]==n-1000)return i+1;}
        return 0;
    }
    /** Full-panel picker drawn after the widgets so no button can sit on top of it. */
    private void toneMenuDraw(GuiGraphicsExtractor g){
        int rows=toneRows(),cell=(w-16)/TONE_COLS;
        fill(g,2,TONE_HEAD-2,w-2,h-2,0xff0b141d);
        fill(g,2,TONE_HEAD-2,w-2,TONE_HEAD,0xff2f6d7d);
        text(g,toneMenu==1?"CTCSS 亚音（Hz）":"DCS 数字码",8,TONE_HEAD+3,0xff9fe6f4);
        text(g,"滚轮翻页  点选生效  点空白关闭",Math.max(112,w-206),TONE_HEAD+3,0xff6f93a5);
        int total=(toneMenu==1?CTCSS.length:DCS.length)+1,start=toneScroll*TONE_COLS,current=toneIndex();
        for(int i=start;i<total&&i<start+rows*TONE_COLS;i++){
            int k=i-start,x=8+(k%TONE_COLS)*cell,y=TONE_TOP+(k/TONE_COLS)*TONE_ROW;
            String label=i==0?"关":toneMenu==1?String.format(Locale.ROOT,"%.1f",CTCSS[i-1]):String.format(Locale.ROOT,"%03d",DCS[i-1]);
            if(i==current)fill(g,x-3,y-2,x+cell-5,y+TONE_ROW-4,0xff2a6f7f);
            text(g,label,x,y,i==current?0xffeafcff:0xffa9cddd);
        }
        int max=toneScrollMax();if(max>0)text(g,(toneScroll+1)+" / "+(max+1),8,h-16,0xff6f93a5);
    }
    private List<Spectrum.Signal> peaks(){
        var out=new ArrayList<Spectrum.Signal>();if(!data.has("signals"))return out;
        for(var item:data.getAsJsonArray("signals")){var p=item.getAsJsonObject();
            try{out.add(new Spectrum.Signal(p.get("hz").getAsLong(),Mode.valueOf(p.get("mode").getAsString()),p.get("bandwidth").getAsInt(),p.get("dbm").getAsDouble()));}catch(RuntimeException ignored){}
        }return out;
    }
    /** Server peaks plus the operator's own carrier, so a keyed radio always draws its spike. */
    private List<Spectrum.Signal> peakList(){
        var out=peaks();if(!bool("keyed"))return out;
        long tx=frequency("tx");if(tx<=0)return out;
        for(var s:out)if(Math.abs(s.hz()-tx)<=60)return out;
        Mode m;try{m=Mode.valueOf(str("mode"));}catch(IllegalArgumentException e){m=Mode.FM;}
        out.add(new Spectrum.Signal(tx,m,m.bandwidth(),-36));return out;
    }
    private boolean ft8(){return tab==3&&str("mode").equals("FT8");}
    private EditBox ftField(String title,int x,int y,int ww,int cap,String value,java.util.function.Consumer<String> change){
        var box=new EditBox(font,left+x,top+y,Math.max(12,ww),17,Component.literal(title));box.setMaxLength(cap);box.setHint(Component.literal(title));box.setValue(value);box.setResponder(change);return addRenderableWidget(box);
    }
    private List<String> messages(){Integer db=null;try{db=Integer.parseInt(ftReport.trim());}catch(NumberFormatException ignored){}
        return radio.Ft8Messages.standard(ftOwn.isBlank()?str("call"):ftOwn,ftPeer,radio.Ft8Messages.grid4(str("grid")),db,bool("ftRrr"));
    }
    private List<JsonObject> ftRows(boolean relevant){
        var rows=new ArrayList<JsonObject>();if(!data.has("ft8Rx"))return rows;
        String my=radio.Ft8Messages.normalize(ftOwn.isBlank()?str("call"):ftOwn),dx=radio.Ft8Messages.normalize(ftPeer);
        for(var el:data.getAsJsonArray("ft8Rx")){var j=el.getAsJsonObject();if(!relevant||radio.Ft8Messages.relevant(j.get("text").getAsString(),my,dx))rows.add(j);}
        Collections.reverse(rows);return rows;
    }
    private int ftLines(){return Math.max(0,(h-220)/11);}
    private void pickCq(JsonObject j){var cq=radio.Ft8Messages.cq(j.get("text").getAsString());
        if(cq==null){ftNotice="请选择 CQ 行，或直接填写对方呼号。";return;}
        ftPeer=cq.call();ftReport=j.get("snr").getAsString();ftDxGrid=cq.grid();ftSelected=0;
        if(bool("ft8Auto"))queueStandard(true);else ftNotice="已读取 CQ 与该条游戏 SNR；尚未发送。";
        rebuild();
    }
    private void queueStandard(boolean automatic){
        String msg=messages().get(ftSelected);
        if(msg.isEmpty()){
            ftNotice=(ftSelected==0||ftSelected==5)&&str("grid").isEmpty()?tr("radio.hamradio.ft8.no_grid"):"字段缺失或不合法；本次未排队。";
            return;
        }
        ftNotice="";send(automatic?"ft8_auto_text":"text",msg);
    }
    private void ftButtons(){
        int half=(w-24)/2,start=h-111,q=(w-24)/3;
        button(bool("ft8Auto")?"自动发送：开":"自动发送：关",w-91,66,82,15,()->{ftNotice="";send("ft8_auto",bool("ft8Auto")?"off":"on");});
        ftField("本台呼号",8,start,q-3,12,ftOwn.isEmpty()?str("call"):ftOwn,v->ftOwn=v);
        ftField("对方呼号",8+q,start,q-3,12,ftPeer,v->ftPeer=v);
        ftField("报告 dB",8+2*q,start,q-3,3,ftReport,v->ftReport=v);
        for(int k=0;k<6;k++){
            final int n=k;
            button((ftSelected==k?"● ":"")+"Tx"+(k+1),8+(k%2)*(half+8),start+19+(k/2)*15,34,14,()->{ftSelected=n;queueStandard(bool("ft8Auto"));rebuild();});
        }
        button("取消排队",8,h-45,70,15,()->{ftNotice="";send("ft8_cancel","");});
        button(bool("ftRrr")?"当前 RRR":"当前 RR73",82,h-45,78,15,()->send("ft8_rrr",bool("ftRrr")?"off":"on"));
    }
    private void ftDisplay(GuiGraphicsExtractor g){
        int half=(w-24)/2,start=h-111;
        fill(g,6,65,w-6,h-2,0xffcfd6dc);fill(g,8,82,8+half,start-24,0xfff7fafc);fill(g,16+half,82,w-8,start-24,0xfff7fafc);
        text(g,font.plainSubstrByWidth("频段活动  点选 CQ",half-2),10,70,0xff173754);
        text(g,font.plainSubstrByWidth("本台／对方活动",Math.max(0,half-87)),18+half,70,0xff173754);
        for(int col=0;col<2;col++){
            var rows=ftRows(col==1);int x=col==0?8:16+half,y=83;
            if(rows.isEmpty()){
                String none=!bool("ft8Listening")?"接收模式未设为 FT8":col==0?"本波段暂无活动（仅显示同波段）":"暂无相关报文";
                text(g,font.plainSubstrByWidth(none,half-4),x+2,y+1,0xff466176);
            }
            for(var j:rows.stream().skip(Math.min(viewOffset,Math.max(0,rows.size()-ftLines()))).limit(ftLines()).toList()){
                String m=j.get("text").getAsString();boolean own=j.has("sender")&&radio.Ft8Messages.normalize(ftOwn.isBlank()?str("call"):ftOwn).equals(radio.Ft8Messages.normalize(j.get("sender").getAsString()));
                if(radio.Ft8Messages.cq(m)!=null)fill(g,x,y,x+half,y+10,0xffd4ecd6);
                if(own)fill(g,x,y,x+half,y+10,0xffe6e0c8);
                String line=own?"TX  "+m:String.format(Locale.ROOT,"%+03d %s",j.get("snr").getAsInt(),m);text(g,font.plainSubstrByWidth(line,half-4),x+2,y+1,0xff13283d);y+=11;
            }
        }
        int sql=num("ft8Sql");
        text(g,"静噪 S"+sql+"  门限 "+(-124+3*sql)+" dBm"+(num("ft8Other")>0?"  另有 "+num("ft8Other")+" 条其他波段报文":""),8,start-22,0xff173754);
        text(g,str("grid").isEmpty()?tr("radio.hamradio.ft8.no_grid"):"本台格网 "+str("grid")+(ftDxGrid.isEmpty()?"":"   对方格网 "+ftDxGrid),8,start-11,0xff173754);
        var msgs=messages();for(int k=0;k<6;k++){
            String msg=msgs.get(k);text(g,font.plainSubstrByWidth(msg.isEmpty()?"—":msg,Math.max(2,half-40)),45+(k%2)*(half+8),start+22+(k/2)*15,0xff173754);
        }
        long tick=frequency("ft8Clock"),due=frequency("ft8Due"),wait=(due>0?due:tick-tick%300+300)-tick;
        fill(g,8,h-5,w-8,h-3,0xffa2adb8);fill(g,8,h-5,8+(int)((w-16)*(tick%300)/300),h-3,0xff247a60);
        String state=!ftNotice.isEmpty()?ftNotice:str("ft8State");
        if(state.isEmpty())state=bool("ft8Auto")?"点击 Tx 排队" : tr("radio.hamradio.ft8.auto_off");
        text(g,bool("ft8ReplyEnabled")?"服务器已允许自动应答":"服务器未启用自动应答",166,h-41,0xff183951);
        text(g,tr("radio.hamradio.ft8.slot_in",String.format(Locale.ROOT,"%.1f",Math.max(0,wait)/20.0))+"  "+state,8,h-27,0xff183951);
        if(due>0)text(g,"等待发送："+str("ft8Queued"),8,h-15,0xff183951);
    }
    private void ensureWaterfallTexture(){
        if(waterfallTex!=null)return;
        var tm=net.minecraft.client.Minecraft.getInstance().getTextureManager();
        if(tm.getTexture(WF_TEX_ID)!=null)tm.release(WF_TEX_ID);
        waterfallTex=new net.minecraft.client.renderer.texture.DynamicTexture("hamradio_panel_waterfall",100,21,false);
        for(int j=0;j<21;j++)for(int i=0;i<100;i++)waterfallTex.getPixels().setPixel(i,j,0xff091522);
        waterfallTex.upload();
        tm.register(WF_TEX_ID,waterfallTex);
        waterfallDirty=false;
    }
    private void uploadWaterfall(){
        if(!waterfallDirty)return;
        ensureWaterfallTexture();
        var img=waterfallTex.getPixels();
        for(int j=0;j<21;j++)for(int i=0;i<100;i++){
            double z0=waterfall[j][i];
            int r=(int)Math.clamp(330*(z0-.35),0,255),gg=(int)Math.clamp(z0*225,0,255),b=(int)Math.clamp(20+z0*250-z0*z0*170,0,255);
            img.setPixel(i,j,0xff000000|(r<<16)|(gg<<8)|b);
        }
        waterfallTex.upload();waterfallDirty=false;
    }
    private void spectrum(GuiGraphicsExtractor g,int x,int y,int sw,int sh){
        if(sh<32||sw<62)return;
        int left=x+30, right=x+sw-2, width=right-left, axis=y+sh-12,div=y+(sh-13)*58/100;
        long now=System.nanoTime(),center=frequency("activeHz");
        var frame=HamClient.AUDIO.tap.frame();
        boolean keyed=bool("keyed");
        boolean live=frame!=null&&frame.center()==center&&now-frame.stamp()<500_000_000L;
        double span=wideSpectrum?50000:16000;
        Mode current;try{current=Mode.valueOf(str("mode"));}catch(IllegalArgumentException e){current=Mode.FM;}
        String modeKey=current.name()+(wideSpectrum?":W":":B");
        if(center!=spectrumCenter||!modeKey.equals(spectrumMode)){clearWaterfall();spectrumCenter=center;spectrumMode=modeKey;lastFftStamp=Long.MIN_VALUE;}
        var sig=peakList();
        if(!wideSpectrum&&live){
            if(frame.stamp()!=lastFftStamp){
                lastFftStamp=frame.stamp();previousRow=now;waterfallDirty=true;
                for(int i=waterfall.length-1;i>0;i--)System.arraycopy(waterfall[i-1],0,waterfall[i],0,100);
                var bins=frame.dbfs();
                for(int i=0;i<100;i++){
                    int a=i*bins.length/100,b=(i+1)*bins.length/100;double max=-140;
                    for(int j=a;j<b;j++)max=Math.max(max,bins[j]);
                    waterfall[0][i]=Math.clamp((max+100)/100,0,1);
                }
            }
        }else{
            long row=now/120_000_000L;
            if(row!=previousRow){
                previousRow=row;waterfallDirty=true;
                for(int i=waterfall.length-1;i>0;i--)System.arraycopy(waterfall[i-1],0,waterfall[i],0,100);
                double floor=data.has("noise")?real("noise"):-130;
                if(wideSpectrum){
                    for(int i=0;i<100;i++){
                        double at=center+(i/99.0-.5)*50000, f=floor+2.1*Math.sin(row*.633+i*1.837)+1.7*Math.cos(i*.085)+1.1*Math.cos(row*.37-i*2.811);
                        waterfall[0][i]=Math.clamp((Spectrum.bin(at,f,sig)+145)/105,0,1);
                    }
                }else if(!sig.isEmpty()){
                    for(int i=0;i<100;i++){double at=center+(i/99.0-.5)*16000;waterfall[0][i]=Math.clamp((Spectrum.bin(at,floor,sig)+145)/105,0,1);}
                }
            }
        }
        uploadWaterfall();
        fill(g,x,y,x+sw,y+sh,0xff091522);
        if(axis>div){
            int destH=Math.max(1,axis-div);
            g.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED,WF_TEX_ID,RadioPanel.this.left+left,RadioPanel.this.top+div,0f,0f,right-left,destH,100,21);
        }
        int mid=left+width/2, bandPx=(int)(width*current.bandwidth()/span);int spread=Math.max(1,bandPx/2);
        fill(g,current==Mode.USB?mid:current==Mode.LSB?mid-2*spread:mid-spread,y,current==Mode.LSB?mid:current==Mode.USB?mid+2*spread:mid+spread,div,0x42459dc6);
        for(int i=0;i<4;i++){int py=y+i*(div-y-1)/3;fill(g,left,py,right,py+1,0xff26394a);text(g,""+(wideSpectrum?-40-35*i:-(100*i/3)),x+1,py,0xff93a9bb);}
        for(int i=0;i<=10;i++){int px=left+i*width/10;fill(g,px,y,px+1,div,0xff26394a);}
        for(int i=0;i<100;i++){
            int a=left+i*width/100,b=Math.max(a+1,left+(i+1)*width/100),yt=div-1-(int)(waterfall[0][i]*(div-y-1));
            int prior=i==0?yt:div-1-(int)(waterfall[0][i-1]*(div-y-1));fill(g,a,Math.min(yt,prior),b,Math.max(yt,prior)+1,0xff77f2c8);
        }
        fill(g,mid,y,mid+1,div,0xffdaa653);
        for(var s:sig){
            double rel=(s.hz()-center)/(double)span;
            if(Math.abs(rel)>.5){int ex=rel<0?left:right-2;fill(g,ex,div-8,ex+2,div,0xff8f7a52);continue;}
            int px=Math.max(left,Math.min(right-1,left+(int)((rel+.5)*width)));fill(g,px,div-8,px+1,div,0xffffb877);
        }
        if(width>=113){text(g,wideSpectrum?"−25 kHz":"−8 kHz",left,axis+1,0xff91aabf);text(g,wideSpectrum?"+25 kHz":"+8 kHz",right-43,axis+1,0xff91aabf);}
        if(wideSpectrum)text(g,"估算 dBm",mid-22,axis+1,0xff91aabf);
        else if(keyed&&live)text(g,"TX 发射中",mid-22,axis+1,0xffffb877);
        else if(live){
            long rbws=Math.round(frame.rbw());
            if(rbws!=cachedRbws){cachedRbws=rbws;cachedScaleLabel="dBFS  RBW "+rbws+" Hz";}
            text(g,width>=145?cachedScaleLabel:"dBFS",width>=145?mid-41:mid-15,axis+1,0xff91aabf);
        }else text(g,sig.isEmpty()?"基带待机":"载波峰值",mid-19,axis+1,0xff91aabf);
    }
}
