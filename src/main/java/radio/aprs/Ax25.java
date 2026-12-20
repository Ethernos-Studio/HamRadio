package radio.aprs;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** AX.25 UI frames: shifted addresses, reflected FCS, LSB-first HDLC. */
public final class Ax25 {
    public record Address(String call,int ssid,boolean flag){
        public Address{
            if(call==null||!call.matches("[A-Z0-9]{1,6}")||ssid<0||ssid>15)throw new IllegalArgumentException("AX.25 callsign/SSID");
        }
        public static Address parse(String text){
            var p=text.toUpperCase(Locale.ROOT).split("-",-1);
            if(p.length>2||p.length==2&&!p[1].matches("(?:[0-9]|1[0-5])"))throw new IllegalArgumentException("AX.25 callsign/SSID");
            return new Address(p[0],p.length==2?Integer.parseInt(p[1]):0,false);
        }
        @Override public String toString(){return call+(ssid==0?"":"-"+ssid);}
    }
    public record Frame(Address destination,Address source,List<Address> path,byte[] info){
        public Frame{
            Objects.requireNonNull(destination);Objects.requireNonNull(source);path=List.copyOf(path);
            if(path.size()>2||info.length>256)throw new IllegalArgumentException("AX.25 UI frame too long");
            info=info.clone();
        }
        @Override public byte[] info(){return info.clone();}
        public Frame repeated(){
            var next=new ArrayList<>(path);
            for(int i=0;i<next.size();i++){
                Address a=next.get(i);
                if(!a.flag&&(a.call.equals("WIDE1")||a.call.equals("WIDE2"))&&a.ssid==1){
                    next.set(i,new Address(a.call,a.ssid,true));return new Frame(destination,source,next,info);
                }
            }
            return null;
        }
    }
    public static int crc(byte[] data){return crc(data,data.length);}
    private static int crc(byte[] data,int length){
        int v=0xffff;
        for(int i=0;i<length;i++){v^=data[i]&255;for(int b=0;b<8;b++)v=(v>>>1)^((v&1)==1?0x8408:0);}
        return v^0xffff;
    }
    private static void writeAddress(ByteArrayOutputStream out,Address a,boolean last){
        for(int i=0;i<6;i++)out.write((i<a.call.length()?a.call.charAt(i):' ')<<1);
        out.write(0x60|(a.ssid<<1)|(a.flag?0x80:0)|(last?1:0));
    }
    public static byte[] body(Frame frame){
        var out=new ByteArrayOutputStream();
        writeAddress(out,frame.destination,false);writeAddress(out,frame.source,frame.path.isEmpty());
        for(int i=0;i<frame.path.size();i++)writeAddress(out,frame.path.get(i),i==frame.path.size()-1);
        out.write(3);out.write(0xf0);out.writeBytes(frame.info);
        int crc=crc(out.toByteArray());out.write(crc&255);out.write(crc>>>8);return out.toByteArray();
    }
    /** Wrap already serialized bytes; useful for negative FCS tests. */
    static boolean[] envelope(byte[] body){
        var bits=new boolean[64+body.length*10];int n=0,ones=0;
        for(int j=0;j<4;j++)n=flag(bits,n);
        for(byte x:body)for(int b=0;b<8;b++){
            boolean bit=((x>>>b)&1)!=0;bits[n++]=bit;
            if(!bit)ones=0;else if(++ones==5){bits[n++]=false;ones=0;}
        }
        for(int j=0;j<2;j++)n=flag(bits,n);
        return Arrays.copyOf(bits,n);
    }
    private static int flag(boolean[] a,int n){for(int b=0;b<8;b++)a[n++]=((0x7e>>>b)&1)!=0;return n;}
    public static boolean[] encode(Frame f){return envelope(body(f));}
    public static Frame decode(boolean[] bits){
        int shift=0,start=-1;
        for(int i=0;i<bits.length;i++){
            shift=(shift>>>1)|(bits[i]?128:0);if(i<7||shift!=0x7e)continue;
            if(start>=0&&i-7>start){Frame f=decodeBody(bits,start,i-7);if(f!=null)return f;}
            start=i+1;
        }
        return null;
    }
    private static Frame decodeBody(boolean[] bits,int start,int end){
        if(end-start>2880)return null;
        var out=new ByteArrayOutputStream();int n=0,word=0,ones=0;
        for(int i=start;i<end;i++){
            boolean b=bits[i];
            if(ones==5){if(b)return null;ones=0;continue;}
            if(b){word|=1<<n;ones++;}else ones=0;
            if(++n==8){out.write(word);word=n=0;}
        }
        byte[] body=out.toByteArray();int check=body.length-2;
        if(n!=0||check<16||crc(body,check)!=((body[check]&255)|((body[check+1]&255)<<8)))return null;
        var addr=new ArrayList<Address>(4);int offset=0;boolean last=false;
        try{
            while(!last&&addr.size()<4&&offset+7<=check){
                byte[] name=new byte[6];for(int j=0;j<6;j++){int x=body[offset++]&255;if((x&1)!=0)return null;name[j]=(byte)(x>>>1);}
                int status=body[offset++]&255;addr.add(new Address(new String(name,StandardCharsets.US_ASCII).stripTrailing(),(status>>>1)&15,(status&128)!=0));last=(status&1)!=0;
            }
            if(!last||addr.size()<2||offset+2>check||body[offset++]!=3||(body[offset++]&255)!=0xf0||check-offset>256)return null;
            return new Frame(addr.get(0),addr.get(1),addr.subList(2,addr.size()),Arrays.copyOfRange(body,offset,check));
        }catch(IllegalArgumentException ex){return null;}
    }
    private Ax25(){}
}
