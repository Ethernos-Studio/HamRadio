package radio;

/** Virtual-layer geometry and approximate attenuation, not an ionosonde forecast. */
final class RotatorPropagation {
    static final double R=6_371_000;
    record Sky(double el,double loss,double muf,double virtualHeight,SpaceWeather.Region region){}
    record Landing(double distance,double height,SpaceWeather.Region region){}
    private static final SpaceWeather.Region[] RETURN_LAYERS={SpaceWeather.Region.E,SpaceWeather.Region.F1,SpaceWeather.Region.F2};
    static Sky solve(double mhz,double metres,boolean day,boolean active){
        return solve(mhz,metres,new SpaceWeather.Conditions(day?1:0,(day?245_000:315_000)+(active?20_000:0),
                (day?7.5:3.6)*(active?1.38:1),day?8:2,0,""));
    }
    static Sky solve(double mhz,double metres,SpaceWeather.Conditions weather){
        return paths(mhz,metres,weather).stream().min(java.util.Comparator.comparingDouble(Sky::loss)).orElse(null);
    }
    static java.util.List<Sky> paths(double mhz,double metres,SpaceWeather.Conditions weather){
        if(mhz<=0||mhz>30)return java.util.List.of();
        var result=new java.util.ArrayList<Sky>(3);
        for(var region:RETURN_LAYERS){
            var sky=solveLayer(mhz,metres,weather.layer(region),weather.layer(SpaceWeather.Region.D).absorption(),38);
            if(sky!=null){
                var first=firstReturn(mhz,sky.el(),weather);
                if(first!=null&&first.region()==region)result.add(sky);
            }
        }
        return result;
    }
    static Sky sporadicE(double mhz,double metres,SpaceWeather.Conditions weather){
        if(mhz<50||mhz>54||weather.sporadicE()<.25)return null;
        return solveLayer(mhz,metres,new SpaceWeather.Layer(SpaceWeather.Region.E,110_000,2+16*weather.sporadicE(),0,28_000),weather.layer(SpaceWeather.Region.D).absorption(),65);
    }
    private static Sky solveLayer(double mhz,double metres,SpaceWeather.Layer layer,double verticalAbsorption,double cap){
        if(mhz<=0||mhz>cap||layer.criticalMHz()<=0||metres<10||metres>4_300_000)return null;
        double g=metres/(2*R),r=R+layer.height();
        double v=r*Math.cos(g)-R,u=r*Math.sin(g),el=Math.atan2(v,u);
        if(el<0)return null;
        double length=Math.hypot(u,v),incidence=(r-R*Math.cos(g))/length;
        double muf=Math.min(cap,layer.criticalMHz()/incidence);
        if(mhz>muf)return null;
        double absorption=verticalAbsorption*Math.pow(4.4/mhz,1.45)*(1+1.6*(1-Math.sin(el)));
        return new Sky(Math.toDegrees(el),RadioPhysics.freeSpace(mhz,2*length)+12+absorption+9*Math.pow(mhz/muf,3),muf,layer.height(),layer.region());
    }
    static double landing(double mhz,double el,boolean day,boolean active){
        return landing(mhz,el,new SpaceWeather.Conditions(day?1:0,(day?245_000:315_000)+(active?20_000:0),
                (day?7.5:3.6)*(active?1.38:1),day?8:2,0,""));
    }
    static double landing(double mhz,double el,SpaceWeather.Conditions weather){
        var path=firstReturn(mhz,el,weather);
        return path==null?-1:path.distance();
    }
    static Landing firstReturn(double mhz,double el,SpaceWeather.Conditions weather){
        if(mhz<=0||mhz>30||el<0||el>90)return null;
        double a=Math.toRadians(el);
        for(var region:RETURN_LAYERS){
            var layer=weather.layer(region);
            if(layer.criticalMHz()<=0)continue;
            double r=R+layer.height();
            double intersection=Math.sqrt(r*r-R*R*Math.cos(a)*Math.cos(a));
            double muf=Math.min(38,layer.criticalMHz()*r/intersection);
            if(mhz>muf+1e-8)continue;
            double t=intersection-R*Math.sin(a);
            double range=2*R*Math.atan2(t*Math.cos(a),R+t*Math.sin(a));
            if(range<=4_300_000)return new Landing(range<10?0:range,layer.height(),region);
            return null;
        }
        return null;
    }
    static double groundLoss(double mhz,double metres,boolean water){
        double km=Math.max(0,metres)/1000;
        return RadioPhysics.freeSpace(mhz,metres)+(water?6:14)+ (water?5:17)*Math.log10(1+km*Math.sqrt(mhz)/(water?85:14));
    }
    // HF main lobe at the physical elevation: off-axis rays do not get the gain at the commanded target.
    static double focus(double cosine){return 10*Math.log10(.0004+.9996*Math.pow(Math.max(0,cosine),10));}
}
