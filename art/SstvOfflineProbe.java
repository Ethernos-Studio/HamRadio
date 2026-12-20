package radio.client;

import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import javax.imageio.ImageIO;
import javax.sound.sampled.*;
import net.fabricmc.loader.api.FabricLoader;
import radio.audio.*;

/** File/codec regression, no game bootstrap or sound device. Use a disposable game directory. */
final class SstvOfflineProbe {
    private static void require(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }
    private static void await(BooleanSupplier done, String label) throws Exception {
        long limit=System.nanoTime()+10_000_000_000L;
        while(!done.getAsBoolean()) { require(System.nanoTime()<limit,label); Thread.sleep(5); }
    }
    private static SstvModem.Image decode(Path wave) throws Exception {
        var image=new AtomicReference<SstvModem.Image>();
        var decoder=new SstvModem.Decoder(image::set);
        try (var pcm=AudioSystem.getAudioInputStream(wave.toFile())) {
            var format=pcm.getFormat();
            require(format.getSampleSizeInBits()==16 && format.getChannels()==1 && !format.isBigEndian(),"Expected signed 16-bit mono little-endian Robot 36 recording");
            byte[] data=pcm.readAllBytes();
            var samples=new double[data.length/2];
            for(int i=0;i<samples.length;i++) samples[i]=(short)((data[2*i]&255)|(data[2*i+1]<<8))/32768.;
            int hz=(int)format.getSampleRate();
            for(int n=0,end=(int)(samples.length*16000L/hz);n<end;n++) decoder.push(AntiAlias.resampleAt(samples,hz,16000,n));
        }
        var result=image.get();
        require(result!=null && result.mode().name().equals("Robot 36") && result.pixels().getWidth()==320 && result.pixels().getHeight()==240,"External Robot 36 recognition and dimensions");
        return result;
    }
    public static void main(String[] args) throws Exception {
        Path root=Path.of(args[0]).toAbsolutePath().normalize();
        Files.createDirectories(root);
        var loader=FabricLoader.getInstance();
        var setter=loader.getClass().getDeclaredMethod("setGameDir",Path.class);
        setter.setAccessible(true);setter.invoke(loader,root);
        var dir=loader.getConfigDir().resolve("hamradio-sstv");
        var custom=root.resolve("custom-received");
        SstvClient.init();
        if(args[1].equals("--reopen")) {
            await(()->SstvClient.exportDirectory.equals(custom),"Restore the saved export folder after restart");
            SstvClient.setDirectory("");
            await(()->SstvClient.exportDirectory.equals(dir.resolve("received")),"Restore the default export folder");
            require(!Files.exists(dir.resolve("export-dir.txt")),"Reset removes persisted override");
            System.out.println("PASS SSTV directory reload/reset");return;
        }
        var image=decode(Path.of(args[1]));
        System.out.println("PASS external Robot 36 recording (320 x 240)");
        Path source=root.resolve("sample.png");
        ImageIO.write(new BufferedImage(12,8,BufferedImage.TYPE_INT_RGB),"png",source.toFile());
        SstvClient.importFile(source.toString());
        await(()->SstvClient.inputPreview!=null,"Import and preview PNG");
        var before=SstvClient.inputPreview;
        SstvClient.importFile(root.resolve("absent.png").toString());
        await(()->SstvClient.txStatus.startsWith("导入失败"),"Invalid import reports an error");
        require(SstvClient.inputPreview==before,"Invalid import retains prior preview");
        SstvClient.start(0);
        await(()->SstvClient.poll()!=null,"Encoder yields a scan frame");
        SstvClient.cancel();require(!SstvClient.active && SstvClient.poll()==null,"Stop invalidates all remaining frames");
        SstvClient.decoded(image);
        await(()->SstvClient.outputPreview!=null,"Preview the independently decoded image");
        var preview=SstvClient.outputPreview;
        SstvClient.setDirectory(custom.toString());
        await(()->SstvClient.exportDirectory.equals(custom),"Set custom export directory");
        require(Files.readString(dir.resolve("export-dir.txt")).equals(custom.toString()),"Persist the export directory");
        SstvClient.save();await(()->SstvClient.rxStatus.startsWith("已保存"),"Save a decoded PNG to custom directory");
        try (var files=Files.list(custom)) {
            var file=files.filter(p->p.toString().endsWith(".png")).findFirst().orElseThrow();
            var saved=ImageIO.read(file.toFile());require(saved.getWidth()==320 && saved.getHeight()==240,"Saved PNG dimensions");
        }
        Files.move(custom,root.resolve("backup-png"));Files.createFile(custom);
        SstvClient.save();await(()->SstvClient.rxStatus.startsWith("保存失败"),"Handle a path that cannot be written as a directory");
        require(SstvClient.outputPreview==preview,"Failed save leaves the received image visible");
        Files.delete(custom);
        SstvClient.save();await(()->SstvClient.rxStatus.startsWith("已保存"),"Retry saves the same received image after clearing the obstacle");
        System.out.println("PASS SSTV import/preview/cancel/PNG/persistence/failure retention");
    }
}
