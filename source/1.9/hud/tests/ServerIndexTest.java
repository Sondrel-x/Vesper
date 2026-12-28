package vesper.play;

public final class ServerIndexTest {
    public static void main(String[] args){
        assert ServerIndex.columns(320,false)==1;
        assert ServerIndex.columns(500,false)==2;
        assert ServerIndex.columns(720,false)==3;
        assert ServerIndex.columns(3840,false)==3;
        assert ServerIndex.columns(3840,true)==1;
        assert ServerIndex.move(-1,3,0)==-1;
        assert ServerIndex.move(0,-3,9)==0;
        assert ServerIndex.move(2,3,9)==5;
        assert ServerIndex.move(6,3,8)==7;
        assert ServerIndex.matches(null,null,"");
        assert !ServerIndex.matches(null," ","abc");
        assert ServerIndex.matches("Survival",null," VIV ");
        assert ServerIndex.matches(null,"Example.org:25565","ORG");
        ServerIndex.remember(null);
        ServerIndex.remember("  ");
        assert ServerIndex.recent().isEmpty();
        ServerIndex.remember("A");
        ServerIndex.remember("b");
        ServerIndex.remember("a");
        assert ServerIndex.recent().equals(java.util.List.of("a","b"));
        var cache=new ServerIndex.Cache<Object>();
        assert ServerIndex.describe("Status 301 ms",14_999_999_999L).equals("Status 301 ms");
        assert ServerIndex.describe("Status 301 ms",15_000_000_000L).equals("Cached 301 ms");
        assert ServerIndex.describe("Offline",Long.MAX_VALUE).equals("Offline");
        assert ServerIndex.accepts("Pending",14_999_999_999L);
        assert !ServerIndex.accepts("Pending",15_000_000_000L);
        assert !ServerIndex.accepts("Offline",1);
        assert !ServerIndex.accepts(null,1);
        assert cache.find(null)==null;
        var old=cache.get("A",Object::new);
        assert old==cache.get("a",Object::new);
        cache.clear();
        var fresh=cache.get("A",Object::new);
        assert !cache.current("A",old);
        assert cache.current("a",fresh);
        for(int i=0;i<10000;i++)ServerIndex.remember("server"+i);
        assert ServerIndex.recent().size()==32;
        assert ServerIndex.recent().getFirst().equals("server9999");
        System.out.println("ServerIndexTest passed");
    }
}

