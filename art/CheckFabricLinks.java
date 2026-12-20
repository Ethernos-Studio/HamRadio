import com.google.gson.*;
import java.io.*;
import java.lang.classfile.*;
import java.lang.classfile.constantpool.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;
import java.util.zip.*;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.metadata.version.VersionPredicate;

/** Offline check; reads archives and bytecode only. Never loads game classes or enters Loader. */
class CheckFabricLinks {
    private static final ClassFile CLASS = ClassFile.of();
    private static final Pattern TYPES = Pattern.compile("L(net/fabricmc/[^;<]+|team/reborn/energy/[^;<]+);");
    private static boolean dependencyClass(String s) {
        return s.startsWith("net/fabricmc/") || s.startsWith("team/reborn/energy/");
    }
    private record Archive(Map<String,byte[]> entries) {
        static Archive read(InputStream stream) throws IOException {
            Map<String,byte[]> entries = new HashMap<>();
            try (var zip = new ZipInputStream(stream)) {
                for (ZipEntry e; (e=zip.getNextEntry())!=null;) if (!e.isDirectory()) {
                    if (entries.putIfAbsent(e.getName(),zip.readAllBytes())!=null) throw new IOException("Duplicate: "+e.getName());
                }
            }
            return new Archive(entries);
        }
        static Archive read(Path path) throws IOException { return read(Files.newInputStream(path)); }
        Archive nested(String path) throws IOException { return read(new ByteArrayInputStream(Objects.requireNonNull(entries.get(path),path))); }
        JsonObject metadata() { return JsonParser.parseString(new String(entries.get("fabric.mod.json"),StandardCharsets.UTF_8)).getAsJsonObject(); }
    }
    private record Symbol(String owner, String name, String descriptor, boolean field, boolean itf) {}
    private final Map<String,byte[]> classes = new HashMap<>();
    private final Map<String,ClassModel> parsed = new HashMap<>();
    private final Map<String,JsonObject> mods = new TreeMap<>();
    private final Set<String> refs = new TreeSet<>();
    private final Set<String> unresolved = new TreeSet<>();
    private final Set<String> access = new TreeSet<>();
    private final ZipFile minecraft;
    private CheckFabricLinks(ZipFile minecraft){this.minecraft=minecraft;}
    private void put(Archive a, boolean register) throws IOException {
        if (register) {
            var meta = a.metadata();
            String id = meta.get("id").getAsString();
            if (mods.putIfAbsent(id,meta)!=null) throw new IOException("Duplicate mod: "+id);
            if (meta.has("jars")) for (var f:meta.getAsJsonArray("jars")) put(a.nested(f.getAsJsonObject().get("file").getAsString()),true);
        }
        for (var e:a.entries.entrySet()) if (e.getKey().endsWith(".class")) {
            String name=e.getKey().substring(0,e.getKey().length()-6);
            if (dependencyClass(name)) {
                var previous=classes.putIfAbsent(name,e.getValue());
                if (previous!=null&&!Arrays.equals(previous,e.getValue())) throw new IOException("Different class definitions: "+name);
            }
        }
        if (register) {
            var meta=a.metadata();
            for (String key:List.of("accessWidener","classTweaker")) if (meta.has(key)) {
                String file=meta.get(key).getAsString();
                String rules=new String(Objects.requireNonNull(a.entries.get(file),file),StandardCharsets.UTF_8);
                for (String line:rules.lines().toList()) {
                    String rule=line.split("#",2)[0].strip().replaceAll("\\s+"," ");
                    if (!rule.isEmpty()) access.add(meta.get("id").getAsString()+":"+rule);
                }
            }
        }
    }
    private void descriptors(String s) {
        var match=TYPES.matcher(s);
        while(match.find()) type(match.group(1));
    }
    private ClassModel model(String name) {
        return parsed.computeIfAbsent(name,k->{
            var bytes=classes.get(k);
            if(bytes!=null)return CLASS.parse(bytes);
            try {
                if(k.equals("java/lang/Object")) {
                    try(var in=Object.class.getResourceAsStream("Object.class")){return CLASS.parse(in.readAllBytes());}
                }
                if(minecraft!=null&&k.startsWith("net/minecraft/")) {
                    var e=minecraft.getEntry(k+".class");
                    if(e!=null)try(var in=minecraft.getInputStream(e)){return CLASS.parse(in.readAllBytes());}
                }
                return null;
            } catch(IOException e){throw new UncheckedIOException(e);}
        });
    }
    private void type(String owner) {
        if (owner.startsWith("[")) { descriptors(owner); return; }
        if (!dependencyClass(owner)) return;
        refs.add(owner);
        if (model(owner)==null) unresolved.add(owner);
    }
    private Integer resolve(Symbol s,String owner,Set<String> seen) {
        if (!seen.add(owner)) return null;
        ClassModel c=model(owner);
        if(c==null) return null;
        if(s.field) {
            for(var f:c.fields()) if(f.fieldName().equalsString(s.name)&&f.fieldType().equalsString(s.descriptor)) return f.flags().flagsMask();
        } else {
            for(var m:c.methods()) if(m.methodName().equalsString(s.name)&&m.methodType().equalsString(s.descriptor)) return m.flags().flagsMask();
            if(s.name.equals("<init>")) return null;
            if((c.flags().flagsMask()&0x0200)!=0){
                var f=resolve(s,"java/lang/Object",seen);
                if(f!=null&&(f&0x0009)==0x0001)return f;
            }
        }
        for(var i:c.interfaces()) { var f=resolve(s,i.asInternalName(),seen); if(f!=null) return f; }
        return c.superclass().isEmpty()?null:resolve(s,c.superclass().get().asInternalName(),seen);
    }
    private void scan(Archive a,Map<Symbol,Integer> reference,boolean baseline) {
        for(var e:a.entries.entrySet()) if(e.getKey().endsWith(".class")) {
            var c=CLASS.parse(e.getValue());
            for(var n:c.constantPool()) {
                if(n instanceof ClassEntry cl) type(cl.asInternalName());
                if(n instanceof NameAndTypeEntry t) descriptors(t.type().stringValue());
                if(n instanceof MethodTypeEntry t) descriptors(t.descriptor().stringValue());
                if(!(n instanceof MemberRefEntry m)||!dependencyClass(m.owner().asInternalName())) continue;
                var s=new Symbol(m.owner().asInternalName(),m.name().stringValue(),m.type().stringValue(),m instanceof FieldRefEntry,m instanceof InterfaceMethodRefEntry);
                refs.add(s.toString());
                var target=model(s.owner);
                var flags=resolve(s,s.owner,new HashSet<>());
                if(flags==null||(!s.field&&s.itf!=((target.flags().flagsMask()&0x0200)!=0))) unresolved.add(s.toString());
                else if(baseline) reference.put(s,flags&0x000f);
                else if(!Objects.equals(reference.get(s),flags&0x000f)) unresolved.add("Changed accessibility/static flag: "+s);
            }
            c.fields().forEach(f->descriptors(f.fieldType().stringValue()));
            c.methods().forEach(m->descriptors(m.methodType().stringValue()));
        }
    }
    private void verifyMeta(JsonObject ham,List<Archive> companions,String loader) throws Exception {
        Map<String,String> versions=new TreeMap<>(Map.of("minecraft","26.2","java","25","fabricloader",loader));
        for(var m:mods.values()) versions.put(m.get("id").getAsString(),m.get("version").getAsString());
        var all=new ArrayList<>(mods.values()); all.add(ham);
        for(var mod:companions){var m=mod.metadata();versions.put(m.get("id").getAsString(),m.get("version").getAsString());all.add(m);}
        for(var m:all) for(String key:List.of("depends","breaks")) if(m.has(key)) {
            // Fabric accepts alternatives (OR) as defined by the respective Loader's version syntax.
            for(var e:m.getAsJsonObject(key).entrySet()) {
                var v=versions.get(e.getKey());
                var terms=e.getValue().isJsonArray()?e.getValue().getAsJsonArray().asList():List.of(e.getValue());
                boolean match=false;
                if(v!=null) for(var t:terms) if(VersionPredicate.parse(t.getAsString()).test(Version.parse(v))) match=true;
                if(match!=key.equals("depends")) throw new IllegalStateException(m.get("id")+" "+key+" "+e+" got "+v);
            }
        }
    }
    public static void main(String[] args) throws Exception {
        if(args.length<5) throw new IllegalArgumentException("Usage: <hamradio.jar> <fabric.mod.json or -> <loader.jar> <core.jar or --reborn RebornCore.jar TechReborn.jar minecraft-client.jar> <baseline API.jar> [candidate API.jar ...]");
        var ham=Archive.read(Path.of(args[0]));
        var meta=args[1].equals("-")?ham.metadata():JsonParser.parseString(Files.readString(Path.of(args[1]))).getAsJsonObject();
        var loader=Archive.read(Path.of(args[2])); String loaderVer=loader.metadata().get("version").getAsString();
        boolean reborn=args[3].equals("--reborn");
        if(reborn&&args.length<8)throw new IllegalArgumentException("Reborn mode requires two companion jars, a Minecraft client jar for inherited declarations and at least one Fabric API jar");
        var core=Archive.read(Path.of(args[reborn?4:3]));
        var tech=reborn?Archive.read(Path.of(args[5])):null;
        var companions=reborn?List.of(core,tech):List.of(core);
        String energyPath="META-INF/jars/energy-5.0.0.jar";
        var energy=ham.nested(energyPath);
        if(reborn){
            if(!core.metadata().get("id").getAsString().equals("reborncore")||!tech.metadata().get("id").getAsString().equals("techreborn"))throw new IllegalArgumentException("Expected Reborn Core and Tech Reborn");
            String embedded="META-INF/jars/RebornCore-"+core.metadata().get("version").getAsString()+".jar";
            if(!Arrays.equals(tech.entries.get(embedded),Files.readAllBytes(Path.of(args[4]))))throw new IllegalStateException("Embedded Reborn Core differs from the standalone release");
        }
        for(var mod:companions){
            String id=mod.metadata().get("id").getAsString();
            for(String path:ham.entries.keySet()) if((path.startsWith("assets/")||path.startsWith("data/"))&&mod.entries.containsKey(path))throw new IllegalStateException(id+" and HamRadio resource collision: "+path);
            if(!Arrays.equals(ham.entries.get(energyPath),mod.entries.get(energyPath)))throw new IllegalStateException("Different shared Energy JARs: "+id);
        }
        for(var entry:core.entries.keySet()) if(!reborn&&entry.endsWith("mixins.json")) {
            var mixins=JsonParser.parseString(new String(core.entries.get(entry),StandardCharsets.UTF_8)).getAsJsonObject();
            for(String side:List.of("mixins","server","client")) if(mixins.has(side)&&!mixins.getAsJsonArray(side).isEmpty()) throw new IllegalStateException("Review Core mixins: "+entry);
        }
        var am=new HashMap<Symbol,Integer>(); var ac=new HashMap<Symbol,Integer>();
        Set<String> baselineAccess=null;
        int first=reborn?7:4;
        try(var minecraft=reborn?new ZipFile(args[6]):null){
            if(minecraft!=null)try(var in=minecraft.getInputStream(minecraft.getEntry("version.json"))){
                var v=JsonParser.parseReader(new InputStreamReader(in,StandardCharsets.UTF_8)).getAsJsonObject();
                if(!v.get("id").getAsString().equals("26.2"))throw new IllegalArgumentException("Expected Minecraft 26.2 bytecode");
            }
            for(int i=first;i<args.length;i++) {
                var c=new CheckFabricLinks(minecraft);
                c.put(loader,false); c.put(Archive.read(Path.of(args[i])),true); c.put(energy,true);
                if(baselineAccess==null) baselineAccess=Set.copyOf(c.access);
                else if(!c.access.containsAll(baselineAccess)) {var missing=new TreeSet<>(baselineAccess);missing.removeAll(c.access);throw new IllegalStateException("Missing baseline access rules: "+missing);}
                c.verifyMeta(meta,List.of(),loaderVer); c.verifyMeta(meta,List.of(core),loaderVer);
                if(reborn)c.verifyMeta(meta,companions,loaderVer);
                c.scan(ham,am,i==first); c.scan(energy,am,i==first);
                if(!c.unresolved.isEmpty()) throw new IllegalStateException("HamRadio/Energy: "+c.unresolved);
                int hamCount=c.refs.size(); c.refs.clear();
                for(var mod:companions)c.scan(mod,ac,i==first);
                if(!c.unresolved.isEmpty()) throw new IllegalStateException("Optional mods: "+c.unresolved);
                System.out.printf("%s + %s: %d mod declarations, %d HamRadio/Energy and %d optional-mod symbols, %d access rules; PASS (offline)%n",
                    loaderVer,c.mods.get("fabric-api").get("version").getAsString(),c.mods.size(),hamCount,c.refs.size(),c.access.size());
            }
        }
    }
}
