import vesper.branding.Branding;
public class BrandingTitleTest {
    public static void main(String[] args){
        assert Branding.TITLE==null&&!Branding.LOADING;
        assert Branding.title("2.2 Preview","1.21.11").equals("Vesper 2.2 Preview - Minecraft 1.21.11");
        assert Branding.title("2.2%20Preview","1.21.11").equals(Branding.title("2.2 Preview","1.21.11"));
        assert Branding.title("2.3","26.1").equals("Vesper 2.3 - Minecraft 26.1");
        assert Branding.title("","1.21.11")==null;
        assert Branding.title("2.2","1.21.11\nprivate")==null;
    }
}
