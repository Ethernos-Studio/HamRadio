package radio;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

public final class Packets {
    public static final int FRAME=320;
    /** Hard character cap used by State.CODEC via writeUtf(json, STATE_JSON_MAX). */
    public static final int STATE_JSON_MAX=16384;
    private Packets() {}
    public record Control(String op,String arg) implements CustomPacketPayload {
        public static final Type<Control> TYPE=new Type<>(HamRadio.id("control"));
        static final StreamCodec<RegistryFriendlyByteBuf,Control> CODEC=StreamCodec.of((b,p)->{b.writeUtf(p.op,32);b.writeUtf(p.arg,160);},b->new Control(b.readUtf(32),b.readUtf(160)));
        @Override public Type<Control> type(){return TYPE;}
    }
    public record Voice(byte[] data) implements CustomPacketPayload {
        public static final Type<Voice> TYPE=new Type<>(HamRadio.id("voice"));
        static final StreamCodec<RegistryFriendlyByteBuf,Voice> CODEC=StreamCodec.of((b,p)->b.writeByteArray(p.data),b->new Voice(b.readByteArray(FRAME)));
        @Override public Type<Voice> type(){return TYPE;}
    }
    public record Audio(byte[] data, int mode, float quality) implements CustomPacketPayload {
        public static final Type<Audio> TYPE=new Type<>(HamRadio.id("audio"));
        static final StreamCodec<RegistryFriendlyByteBuf,Audio> CODEC=StreamCodec.of((b,p)->{b.writeByteArray(p.data);b.writeVarInt(p.mode);b.writeFloat(p.quality);},b->new Audio(b.readByteArray(FRAME),b.readVarInt(),b.readFloat()));
        @Override public Type<Audio> type(){return TYPE;}
    }
    /** Optional extension: same 20 ms compressed PCM; routing metadata is not amplified before summing. */
    public record ChannelFrame(byte[] data,int mode,long source,long sequence,float gain,float offset,boolean quiet) implements CustomPacketPayload {
        public static final Type<ChannelFrame> TYPE=new Type<>(HamRadio.id("channel_frame"));
        static final StreamCodec<RegistryFriendlyByteBuf,ChannelFrame> CODEC=StreamCodec.of((b,p)->{
            b.writeByteArray(p.data);b.writeVarInt(p.mode);b.writeLong(p.source);b.writeLong(p.sequence);b.writeFloat(p.gain);b.writeFloat(p.offset);b.writeBoolean(p.quiet);
        },b->new ChannelFrame(b.readByteArray(FRAME),b.readVarInt(),b.readLong(),b.readLong(),b.readFloat(),b.readFloat(),b.readBoolean()));
        @Override public Type<ChannelFrame> type(){return TYPE;}
    }
    public record State(String op,String json) implements CustomPacketPayload {
        public static final Type<State> TYPE=new Type<>(HamRadio.id("state"));
        static final StreamCodec<RegistryFriendlyByteBuf,State> CODEC=StreamCodec.of((b,p)->{b.writeUtf(p.op,16);b.writeUtf(p.json,STATE_JSON_MAX);},b->new State(b.readUtf(16),b.readUtf(STATE_JSON_MAX)));
        @Override public Type<State> type(){return TYPE;}
    }
    public record Placement(boolean active,long[] blue,long[] red) implements CustomPacketPayload {
        public static final Type<Placement> TYPE=new Type<>(HamRadio.id("placement"));
        static final StreamCodec<RegistryFriendlyByteBuf,Placement> CODEC=StreamCodec.of((b,p)->{b.writeBoolean(p.active);put(b,p.blue);put(b,p.red);},b->new Placement(b.readBoolean(),get(b),get(b)));
        private static void put(RegistryFriendlyByteBuf b,long[] v){b.writeVarInt(v.length);for(long n:v)b.writeLong(n);}
        private static long[] get(RegistryFriendlyByteBuf b){int n=b.readVarInt();if(n<0||n>8192)throw new IllegalArgumentException("Invalid antenna preview size");long[] a=new long[n];for(int i=0;i<n;i++)a[i]=b.readLong();return a;}
        @Override public Type<Placement> type(){return TYPE;}
    }
    public record TailImport(byte[] pcm) implements CustomPacketPayload {
        public static final int LIMIT=24_000;
        public static final Type<TailImport> TYPE=new Type<>(HamRadio.id("tail_import"));
        static final StreamCodec<RegistryFriendlyByteBuf,TailImport> CODEC=StreamCodec.of((b,p)->b.writeByteArray(p.pcm),b->new TailImport(b.readByteArray(LIMIT)));
        @Override public Type<TailImport> type(){return TYPE;}
    }
    public record TailPlay(byte[] pcm) implements CustomPacketPayload {
        public static final Type<TailPlay> TYPE=new Type<>(HamRadio.id("tail_play"));
        static final StreamCodec<RegistryFriendlyByteBuf,TailPlay> CODEC=StreamCodec.of((b,p)->b.writeByteArray(p.pcm),b->new TailPlay(b.readByteArray(TailImport.LIMIT)));
        @Override public Type<TailPlay> type(){return TYPE;}
    }
    static void init(){
        PayloadTypeRegistry.serverboundPlay().register(TailImport.TYPE,TailImport.CODEC);PayloadTypeRegistry.clientboundPlay().register(TailPlay.TYPE,TailPlay.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Placement.TYPE,Placement.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(ChannelFrame.TYPE,ChannelFrame.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Control.TYPE,Control.CODEC);PayloadTypeRegistry.serverboundPlay().register(Voice.TYPE,Voice.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(State.TYPE,State.CODEC);PayloadTypeRegistry.clientboundPlay().register(Audio.TYPE,Audio.CODEC);
    }
    // 16 bit signed PCM compressed to an 8 bit sample. No audio stored or written to disk.
    public static byte encode(int x){return (byte)(Math.signum(x)*Math.round(127*Math.log1p(255*Math.abs((double)x)/32768)/Math.log(256)));}
    public static short decode(byte b){return (short)(Math.signum(b)*Math.min(32767,Math.round(32768*Math.expm1(Math.log(256)*Math.abs(b)/127)/255)));}
}
