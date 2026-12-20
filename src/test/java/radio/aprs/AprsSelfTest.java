package radio.aprs;

import java.nio.charset.StandardCharsets;
import java.util.*;

public final class AprsSelfTest {
    private static void check(boolean good,String message){if(!good)throw new AssertionError(message);}
    public static void main(String[] args){run();System.out.println("APRS codec and channel policy checks passed");}
    public static void run(){
        check(Ax25.crc("123456789".getBytes(StandardCharsets.US_ASCII))==0x906e,"CRC-16/X-25 vector");
        var payload=new byte[256];Arrays.fill(payload,(byte)0xff);payload[17]=0x7e;
        var path=List.of(Ax25.Address.parse("WIDE1-1"),Ax25.Address.parse("WIDE2-1"));
        var f=new Ax25.Frame(new Ax25.Address("APRS",0,true),Ax25.Address.parse("N0ABC-15"),path,payload);
        var body=Ax25.body(f);check((body[13]&0xff)==0x7e&&(body[27]&0xff)==0x63,"SSID shifted 1 bit and extension bit only on last entry");
        check(Arrays.equals(Ax25.decode(Ax25.encode(f)).info(),payload),"bit stuffing: long runs and flag-valued payload");
        var bits=Ax25.encode(f);
        for(var profile:Afsk.Profile.values()){
            var pcm=Afsk.modulate(bits,profile);var round=Afsk.demodulate(pcm,profile,bits.length);
            check(round!=null&&Arrays.equals(round.info(),payload)&&round.source().ssid()==15&&round.path().equals(path),"AFSK and AX.25 round trip "+profile);
            var corrupt=body.clone();corrupt[36]^=1;var bad=Ax25.envelope(corrupt);
            check(Afsk.demodulate(Afsk.modulate(bad,profile),profile,bad.length)==null,"one-bit FCS failure "+profile);
            var d=new Afsk.Decoder(profile,bits.length);
            for(int i=0;i<pcm.length;i+=Afsk.FRAME)for(int j=i;j<Math.min(i+Afsk.FRAME,pcm.length);j++)d.push(pcm[j]);
            check(d.finish()!=null,"20ms chunked stream retains correlator phase");
        }
        check(f.repeated().path().get(0).flag()&&f.repeated().repeated().path().get(1).flag()&&f.repeated().repeated().repeated()==null,"two-hop H flags");
        check(Afsk.profile(10_147_600)==Afsk.Profile.HF&&Afsk.profile(144_000_000)==Afsk.Profile.VHF&&Afsk.profile(148_000_000)==Afsk.Profile.VHF&&Afsk.profile(433_000_000)==null,"band admission");
        int shortHits=0,longHits=0,previous=0;
        for(int snr=8;snr<=16;snr++){
            shortHits=longHits=0;
            for(int i=0;i<3000;i++){
                var receiver=new UUID(0x7e,i);
                if(PacketAccess.survives(snr,20,123,receiver))shortHits++;
                if(PacketAccess.survives(snr,45,123,receiver))longHits++;
            }
            check(shortHits>=previous&&(snr==8||shortHits>longHits),"short/long survival and monotonic SNR");previous=shortHits;
        }
        var id=new UUID(13,67);int wait=PacketAccess.backoff(17,id);
        check(wait>=1&&wait<=8&&wait==PacketAccess.backoff(17,id),"deterministic CSMA1–8 ticks");
        check(!PacketAccess.captured(16,10)&&PacketAccess.captured(16.01,10)&&!PacketAccess.captured(16,16),"capture threshold strictly greater than 6 dB");
    }
    private AprsSelfTest(){}
}
