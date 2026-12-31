package radio.client;

import radio.Packets;
import radio.audio.*;
import net.fabricmc.loader.api.FabricLoader;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import javax.imageio.ImageIO;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;

final class SstvClient {
    private static final Path DIR=FabricLoader.getInstance().getConfigDir().resolve("hamradio-sstv");
    private static final Path DEFAULT=DIR.resolve("received");
    private static final Path SETTINGS=DIR.resolve("export-dir.txt");
    private record Frame(int run,byte[] pcm){}
    record Preview(int width,int height,int[] pixels){}
    private static final ArrayBlockingQueue<Frame> TX=new ArrayBlockingQueue<>(10);
    private static final byte[] END=new byte[0];
    private static volatile int token,importToken;
    static volatile boolean active,rxEnabled,rxWanted;
    static volatile int rxMode=-1;
    static volatile double rxProgress,txProgress;
    private static volatile int sent,total;
    static volatile String txStatus="先导入图片",rxStatus="等待接收",directoryStatus="";
    static volatile Path exportDirectory=DEFAULT;
    private static volatile BufferedImage imported;
    static volatile Preview inputPreview,outputPreview;
    private static volatile SstvModem.Image last;
    private static final java.util.concurrent.ExecutorService FILES=java.util.concurrent.Executors.newSingleThreadExecutor(r->Thread.ofVirtual().name("hamradio-sstv-files").unstarted(r));

    static void init(){FILES.execute(()->{
        try{Files.createDirectories(DIR);if(Files.isRegularFile(SETTINGS))exportDirectory=Path.of(Files.readString(SETTINGS).strip()).toAbsolutePath().normalize();}
        catch(java.io.IOException|RuntimeException e){directoryStatus="无法读取路径设置，使用默认目录";}
    });}
    static void importFile(String file){importPath(file==null?null:Path.of(file));}
    /** Opens the native-style system file dialog on a background thread so the game render loop never stalls. */
    static void chooseFile(){
        if(active){txStatus="正在发射，请先停止再换图";return;}
        Thread.ofPlatform().daemon().name("hamradio-sstv-file-dialog").start(()->{
            try{
                final Path[] chosen=new Path[1];
                javax.swing.SwingUtilities.invokeAndWait(()->{
                    var chooser=new javax.swing.JFileChooser();
                    chooser.setDialogTitle("选择 SSTV 发送图片");
                    Path dir=Files.isDirectory(exportDirectory)?exportDirectory:DIR;
                    chooser.setCurrentDirectory(dir.toFile());
                    chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("图片文件 (*.png, *.jpg, *.jpeg, *.bmp, *.gif)","png","jpg","jpeg","bmp","gif"));
                    if(chooser.showOpenDialog(null)==javax.swing.JFileChooser.APPROVE_OPTION&&chooser.getSelectedFile()!=null)chosen[0]=chooser.getSelectedFile().toPath();
                });
                if(chosen[0]!=null)importPath(chosen[0]);
            }catch(Exception e){txStatus="系统选图窗口不可用；可直接把图片文件拖进本窗口";}
        });
    }
    /** Accepts dropped files or JFileChooser absolute paths as well as relative paths inside config/hamradio-sstv. */
    static void importPath(Path supplied){
        if(active){txStatus="正在发射，请先停止再换图";return;}
        if(supplied==null){txStatus="未选择文件";return;}
        final int request=++importToken;
        final String file=supplied.toString();
        txStatus="正在导入…";
        FILES.execute(()->{
            try{
                Path path=(supplied.isAbsolute()?supplied:DIR.resolve(supplied)).normalize();
                if(!file.matches("(?i).+\\.(png|jpe?g|bmp|gif)")||!Files.isRegularFile(path)||Files.size(path)>16*1024*1024)throw new java.io.IOException();
                try(var input=ImageIO.createImageInputStream(path.toFile())){
                    var readers=ImageIO.getImageReaders(input);if(!readers.hasNext())throw new java.io.IOException();var reader=readers.next();
                    try{reader.setInput(input,true,true);if((long)reader.getWidth(0)*reader.getHeight(0)>12_000_000)throw new java.io.IOException();
                        var image=reader.read(0);var preview=preview(image);if(importToken!=request)return;
                        imported=image;inputPreview=preview;txProgress=0;
                        txStatus="已导入："+image.getWidth()+" × "+image.getHeight();
                    }finally{reader.dispose();}
                }
            }catch(Exception e){if(importToken==request)txStatus="导入失败：检查路径、格式或大小；原图保留";}
        });
    }
    static void start(int index){
        if(active)return;
        var source=imported;if(source==null){txStatus="请先导入图片";return;}
        var spec=SstvModes.MODES.get(index);active=true;int run=++token;TX.clear();txStatus="编码中…";txProgress=0;sent=0;total=SstvModem.frameCount(spec);
        Thread.ofVirtual().name("hamradio-sstv-encode").start(()->{
            try{
                var encoder=new SstvModem.Encoder(spec,source);byte[] f;
                while(token==run&&(f=encoder.next())!=null)offer(run,f);
                for(int i=0;i<3&&token==run;i++)offer(run,new byte[Packets.FRAME]);
                offer(run,END);
            }catch(Exception e){if(token==run){cancel();txStatus="编码失败";}}
        });
    }
    private static void offer(int run,byte[] pcm)throws InterruptedException{var frame=new Frame(run,pcm);while(token==run&&!TX.offer(frame,30,TimeUnit.MILLISECONDS)){} }
    static byte[] poll(){
        Frame frame;
        while((frame=TX.poll())!=null){
            if(frame.run()!=token)continue;
            var pcm=frame.pcm();if(pcm==END){active=false;txProgress=1;txStatus="扫描音已发完";return null;}
            txStatus="发射扫描音中";txProgress=Math.min(1,++sent/(double)Math.max(1,total));return pcm;
        }
        return null;
    }
    static void cancel(){token++;active=false;TX.clear();}
    private static final java.util.concurrent.atomic.AtomicInteger previewSeq=new java.util.concurrent.atomic.AtomicInteger();
    static void partial(SstvModem.Image image){
        last=image;
        boolean finishedProgress=rxProgress<=0.001;
        rxStatus=finishedProgress?"已保留部分图像（同步结束/中断）  "+image.mode().name():"实时解码  "+image.mode().name()+"  "+(int)Math.round(rxProgress*100)+"%";
        int seq=previewSeq.incrementAndGet();
        FILES.execute(()->{var p=preview(image.pixels());if(seq==previewSeq.get())outputPreview=p;});
    }
    static void decoded(SstvModem.Image image){
        previewSeq.incrementAndGet();
        last=image;rxStatus="已解码  "+image.mode().name()+"  "+image.pixels().getWidth()+"×"+image.pixels().getHeight();
        int seq=previewSeq.get();
        FILES.execute(()->{var preview=preview(image.pixels());if(seq==previewSeq.get()||last==image)outputPreview=preview;});
    }
    private static Preview preview(BufferedImage image){
        double scale=Math.min(64.0/image.getWidth(),42.0/image.getHeight());
        int w=Math.max(1,(int)Math.round(image.getWidth()*scale)),h=Math.max(1,(int)Math.round(image.getHeight()*scale));
        var thumb=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);var g=thumb.createGraphics();
        try{g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);g.drawImage(image,0,0,w,h,null);}finally{g.dispose();}
        return new Preview(w,h,thumb.getRGB(0,0,w,h,null,0,w));
    }
    static void setDirectory(String value){FILES.execute(()->{
        try{
            Path path=value.isBlank()?DEFAULT:Path.of(value).toAbsolutePath().normalize();
            Files.createDirectories(path);if(!Files.isDirectory(path)||!Files.isWritable(path))throw new java.io.IOException();
            Path probe=Files.createTempFile(path,".hamradio-write-",".tmp");Files.delete(probe);
            Files.createDirectories(DIR);
            if(value.isBlank())Files.deleteIfExists(SETTINGS);else Files.writeString(SETTINGS,path.toString());
            exportDirectory=path;directoryStatus="已应用导出目录";
        }catch(java.io.IOException|RuntimeException e){directoryStatus="目录无效或不可写，仍使用原目录";}
    });}
    static void save(){
        var image=last;if(image==null){rxStatus="还没有完整解码的图像";return;}
        FILES.execute(()->{
            Path file=null;
            try{
                Path folder=exportDirectory;Files.createDirectories(folder);file=Files.createTempFile(folder,"sstv-",".png");
                if(!ImageIO.write(image.pixels(),"png",file.toFile()))throw new java.io.IOException();rxStatus="已保存 "+file.getFileName();
            }catch(java.io.IOException|RuntimeException e){if(file!=null)try{Files.deleteIfExists(file);}catch(java.io.IOException ignored){}rxStatus="保存失败，接收图片仍可重新保存";}
        });
    }
    private SstvClient(){}
}
