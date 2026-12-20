package radio.orbit;

import java.time.Instant;
import java.util.*;

/** SGP4 TEME position converted to ECEF with GMST, then WGS84 topocentric ENU. */
public final class Orbit {
    public record Look(double az,double el,double range){}
    public record Pass(long rise,long peak,long set,double max){}
    public record Observer(double lat,double lon,double km){}
    private final TLE tle;
    public Orbit(String a,String b,int id){
        if(!valid(a,'1',id)||!valid(b,'2',id))throw new IllegalArgumentException("Bad TLE checksum/id");
        tle=new TLE(a,b);if(tle.getEpoch()==null||tle.getParseErrors()!=null||!Double.isFinite(tle.getN())||tle.getN()<.05||tle.getN()>20)throw new IllegalArgumentException("Bad TLE elements");
    }
    public static Orbit omm(int id,Instant time,double motion,double eccentricity,double inclination,double node,double perigee,double anomaly,double bstar,double ndot,double nddot){
        for(double v:new double[]{motion,eccentricity,inclination,node,perigee,anomaly,bstar,ndot,nddot})if(!Double.isFinite(v))throw new IllegalArgumentException("Nonfinite OMM");
        if(motion<.05||motion>20||eccentricity<0||eccentricity>=1||inclination<0||inclination>180)throw new IllegalArgumentException("Invalid OMM elements");
        var t=new TLE();t.rec=new ElsetRec();t.objectID=Integer.toString(id);t.epoch=Date.from(time);
        var utc=time.atOffset(java.time.ZoneOffset.UTC);t.rec.epochyr=utc.getYear()%100;
        t.rec.epochdays=utc.getDayOfYear()+utc.toLocalTime().toNanoOfDay()/86_400e9;
        double[] jd=SGP4.jday(utc.getYear(),utc.getMonthValue(),utc.getDayOfMonth(),utc.getHour(),utc.getMinute(),utc.getSecond()+utc.getNano()/1e9);
        t.rec.jdsatepoch=jd[0];t.rec.jdsatepochF=jd[1];t.n=motion;t.ecc=eccentricity;t.incDeg=inclination;t.raanDeg=node;t.argpDeg=perigee;t.maDeg=anomaly;t.bstar=bstar;t.ndot=ndot;t.nddot=nddot;t.setValsToRec();
        return new Orbit(t);
    }
    private Orbit(TLE tle){this.tle=tle;}
    private static boolean valid(String s,char line,int id){
        if(s.length()!=69||s.charAt(0)!=line||!s.substring(2,7).equals(String.format(Locale.ROOT,"%05d",id))||!Character.isDigit(s.charAt(68)))return false;
        int n=0;for(int i=0;i<68;i++){char c=s.charAt(i);if(c>='0'&&c<='9')n+=c-'0';else if(c=='-')n++;}return n%10==s.charAt(68)-'0';
    }
    public long epoch(){return tle.getEpoch().toInstant().getEpochSecond();}
    public boolean fresh(long utc){return utc-epoch()<=7*86400L&&epoch()-utc<=86400;}
    public synchronized double[] km(long utc){return position((utc*1000L-tle.getEpoch().getTime())/60_000.0);}
    public synchronized double[] position(double minutesAfterEpoch){double[][] rv=tle.getRV(minutesAfterEpoch);double[] v=rv[0];if(tle.getSgp4Error()!=0||!Double.isFinite(v[0])||!Double.isFinite(v[1])||!Double.isFinite(v[2]))return null;return v;}
    public boolean sunlight(long utc){
        double[] r=km(utc);if(r==null)return false;
        double d=utc/86400.0+2440587.5-2451545, g=Math.toRadians((357.528+.9856003*d)%360), lambda=Math.toRadians((280.460+.9856474*d+1.915*Math.sin(g)+.020*Math.sin(2*g))%360), ob=Math.toRadians(23.439-.0000004*d);
        double projection=r[0]*Math.cos(lambda)+r[1]*Math.cos(ob)*Math.sin(lambda)+r[2]*Math.sin(ob)*Math.sin(lambda);
        return projection>0||Math.sqrt(Math.max(0,r[0]*r[0]+r[1]*r[1]+r[2]*r[2]-projection*projection))>6378.137;
    }
    public Look look(long utc,Observer o){
        double[] r=km(utc);if(r==null)return null;double t=(utc/86400.0+2440587.5-2451545)/36525;
        double g=Math.toRadians((280.46061837+360.98564736629*(utc/86400.0+2440587.5-2451545)+.000387933*t*t-t*t*t/38710000)%360);
        double phi=Math.toRadians(o.lat),lam=Math.toRadians(o.lon),s=Math.sin(phi),c=Math.cos(phi),sl=Math.sin(lam),cl=Math.cos(lam),e2=.00669437999014;
        double n=6378.137/Math.sqrt(1-e2*s*s), x=Math.cos(g)*r[0]+Math.sin(g)*r[1]-(n+o.km)*c*cl, y=-Math.sin(g)*r[0]+Math.cos(g)*r[1]-(n+o.km)*c*sl,z=r[2]-(n*(1-e2)+o.km)*s;
        double e=-sl*x+cl*y, north=-s*cl*x-s*sl*y+c*z,up=c*cl*x+c*sl*y+s*z;
        return new Look((Math.toDegrees(Math.atan2(e,north))+360)%360,Math.toDegrees(Math.atan2(up,Math.hypot(e,north))),Math.hypot(Math.hypot(e,north),up));
    }
    double el(long t,Observer o){Look l=look(t,o);return l==null?-90:l.el;}
    private long crossing(long a,long b,Observer p,boolean rise){while(b-a>1){long m=(a+b)/2;if((el(m,p)>0)==rise)b=m;else a=m;}return b;}
    public List<Pass> passes(long now,Observer p){
        List<Pass> out=new ArrayList<>(); final int step=20; long prev=now,rise=0;
        if(el(now,p)>0){long before=now;while(now-before<7200&&el(before,p)>0)before-=step;rise=crossing(before,now,p,true);}
        for(long u=now+step;u<now+30*86400L&&out.size()<30;u+=step){
            if(el(u,p)>0){if(rise==0)rise=crossing(prev,u,p,true);}else if(rise!=0){long set=crossing(prev,u,p,false),l=rise,h=set;while(h-l>4){long a=l+(h-l)/3,b=h-(h-l)/3;if(el(a,p)<el(b,p))l=a;else h=b;}long peak=l;double max=el(l,p);for(long k=l+1;k<=h;k++){double v=el(k,p);if(v>max){max=v;peak=k;}}out.add(new Pass(rise,peak,set,max));rise=0;}prev=u;
        }return List.copyOf(out);
    }
}
