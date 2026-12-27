import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;

// java tools/SignRelease.java <directory> <version> <code> <notes.txt>
class SignRelease {
    public static void main(String[] args) throws Exception {
        var dir=Path.of(args[0]);
        var version=args[1];
        int code=Integer.parseInt(args[2]);
        if(!version.matches("[0-9]+[.][0-9]+[.][0-9]+") || code<=0) throw new IllegalArgumentException();
        var notes=Files.readString(Path.of(args[3])).strip().replace("\\","\\\\").replace("\"","\\\"").replace("\r","").replace("\n","\\n");
        if(notes.chars().anyMatch(c->c<32)) throw new IllegalArgumentException("Control character in notes");
        var entries=new StringJoiner(",");
        for(var abi:List.of("arm64-v8a","armeabi-v7a","x86","x86_64","universal")){
            var file=dir.resolve("Clash-Pulse-"+version+"-"+abi+".apk");
            var md=MessageDigest.getInstance("SHA-256");
            try(var input=new DigestInputStream(Files.newInputStream(file),md)){
                input.transferTo(OutputStream.nullOutputStream());
            }
            entries.add("\""+abi+"\":{\"size\":"+Files.size(file)+",\"sha256\":\""+HexFormat.of().formatHex(md.digest())+"\"}");
        }
        var payload=("{\"package\":\"com.github.metacubex.clash.claudecheck.meta\",\"code\":"+code+
            ",\"version\":\""+version+"\",\"notes\":\""+notes+"\",\"files\":{"+entries+"}}").getBytes(UTF_8);
        var props=new Properties();
        var path=Path.of(System.getenv("PULSE_SIGNING")).toAbsolutePath();
        try(var in=Files.newInputStream(path)){ props.load(in); }
        var store=KeyStore.getInstance(path.resolveSibling(props.getProperty("keystore.file")).toFile(),
            props.getProperty("keystore.password").toCharArray());
        String alias=props.getProperty("key.alias");
        var sig=Signature.getInstance("SHA256withRSA");
        sig.initSign((PrivateKey)store.getKey(alias,props.getProperty("key.password").toCharArray()));
        sig.update(payload);
        byte[] signed=sig.sign();
        sig.initVerify(store.getCertificate(alias));
        sig.update(payload);
        if(!sig.verify(signed)) throw new SignatureException();
        var enc=Base64.getEncoder();
        String json="{\"payload\":\""+enc.encodeToString(payload)+"\",\"signature\":\""+enc.encodeToString(signed)+"\"}";
        if(json.length()>=65536)throw new IllegalArgumentException("Release notes too long");
        Files.writeString(dir.resolve("pulse.json"),json);
    }
}
