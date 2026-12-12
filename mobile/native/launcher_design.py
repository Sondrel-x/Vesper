"""Vesper desktop visual identity for the native Android shell.

Run after the runtime and profile patches. Retain the native view IDs and
listeners so account, profile, launch, downloads and renderer behavior stay intact.
"""
from pathlib import Path
import re
import xml.etree.ElementTree as ET

HERE = Path(__file__).resolve().parent
NS = '{http://schemas.android.com/apk/res/android}'

PALETTE = {
    "minebutton_color": "#85E8C4",
    "background_app": "#0F191D",
    "background_overlay": "#405658",
    "background_status_bar": "#0F191D",
    "background_bottom_bar": "#1B2D31",
    "primary_text": "#F1F7EF",
    "secondary_text": "#B1C4C6",
}

def replace(path, old, new):
    value = path.read_text()
    if old not in value:
        raise ValueError(f"Vesper design anchor missing in {path}: {old}")
    path.write_text(value.replace(old, new, 1))

def shape(fill, stroke=None, radius=14):
    return ('<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">'
            f'<solid android:color="{fill}"/><corners android:radius="{radius}dp"/>'
            + (f'<stroke android:width="1dp" android:color="{stroke}"/>' if stroke else '')
            + '</shape>')

def ripple(fill, stroke=None, radius=14):
    return ('<ripple xmlns:android="http://schemas.android.com/apk/res/android" android:color="#3385E8C4">'
            '<item>' + shape(fill, stroke, radius) + '</item></ripple>')

def write_xml(path, value):
    ET.fromstring(value)
    path.write_text(value + '\n')

def apply_android_design(root):
    res = root / "app_pojavlauncher/src/main/res"
    layout = res / "layout"
    drawable = res / "drawable"
    colors = res / "values/colors.xml"
    s = colors.read_text()
    for name, color in PALETTE.items():
        s, n = re.subn(r'(<color name="' + name + r'">)[^<]+(</color>)',
                       lambda m: m[1] + color + m[2], s)
        if n != 1:
            raise ValueError("Missing native color: " + name)
    write_xml(colors, s)
    write_xml(drawable / "vesper_panel.xml", shape("#1B2D31", "#405658"))
    write_xml(drawable / "vesper_action.xml", ripple("#243F42", "#405658"))
    write_xml(drawable / "vesper_play.xml", ripple("#85E8C4", None, 14))
    write_xml(drawable / "vesper_hero.xml",
              '<shape xmlns:android="http://schemas.android.com/apk/res/android">'
              '<gradient android:angle="315" android:startColor="#294C48" android:endColor="#16262C"/>'
              '<corners android:radius="20dp"/><stroke android:width="1dp" android:color="#405658"/>'
              '</shape>')
    # Theme settings and profile dialogs as well as the home screen.
    styles = res / "values/styles.xml"
    replace(styles, '<item name="windowNoTitle">true</item>',
            '<item name="windowNoTitle">true</item>\n'
            '        <item name="android:windowBackground">@color/background_app</item>\n'
            '        <item name="colorAccent">@color/minebutton_color</item>\n'
            '        <item name="android:colorAccent">@color/minebutton_color</item>')
    # Use a bespoke home layout; every required native ID remains available.
    old = ET.parse(layout / "fragment_launcher.xml").getroot()
    new = (HERE / "launcher_home.xml").read_text()
    parsed = ET.fromstring(new)
    old_ids = {e.get(NS + "id") for e in old.iter() if e.get(NS + "id")}
    new_ids = {e.get(NS + "id") for e in parsed.iter() if e.get(NS + "id")}
    retired = {"@+id/center_guideline", "@+id/social_divider", "@+id/_background_display_view"}
    if old_ids - new_ids - retired:
        raise ValueError(f"Missing launcher IDs: {old_ids - new_ids - retired}")
    write_xml(layout / "fragment_launcher.xml", new)
    # Distinct profile creation card and profile selector cards.
    profile = layout / "fragment_profile_type.xml"
    replace(profile, '<Button android:id="@+id/vesper_profile" android:text="Vesper profile"\n            android:layout_width="match_parent" android:layout_height="wrap_content"/>',
            '<TextView android:layout_width="match_parent" android:layout_height="wrap_content" '
            'android:text="CREATE A PROFILE" android:textColor="#85E8C4" android:textStyle="bold" '
            'android:textSize="13sp" android:layout_marginTop="20dp" android:layout_marginBottom="10dp"/>'
            '<Button android:id="@+id/vesper_profile" android:text="Vesper • Optimized Fabric" '
            'android:layout_width="match_parent" android:layout_height="64dp" '
            'android:background="@drawable/vesper_play" android:textColor="#0F191D" '
            'android:textAllCaps="false" android:textStyle="bold"/>'
            '<TextView android:layout_width="match_parent" android:layout_height="wrap_content" '
            'android:text="Minecraft Java 1.21.11 • isolated mods, packs and settings" '
            'android:textColor="#B1C4C6" android:layout_marginTop="8dp"/>')
    replace(layout / "item_version_profile_layout.xml",
            'android:background="?attr/selectableItemBackground"',
            'android:background="@drawable/vesper_action" android:textColor="@color/primary_text"')
    # Top account bar remains native but uses Vesper surface and separates settings.
    activity = layout / "activity_pojav_launcher.xml"
    replace(activity, 'android:background="@android:color/transparent">', 'android:background="@color/background_app">')
    replace(activity, 'android:id="@+id/account_spinner"\n        android:layout_width="match_parent"',
            'android:id="@+id/account_spinner"\n        android:layout_width="0dp"\n'
            '        app:layout_constraintStart_toStartOf="parent"\n'
            '        app:layout_constraintEnd_toStartOf="@id/setting_button"')
    replace(activity, 'android:background="?attr/selectableItemBackground"', 'android:background="@drawable/vesper_action"')
    # Keep runtime credit, but remove stock name from user-facing base strings.
    strings = res / "values/strings.xml"
    s = strings.read_text()
    for old_name, new_name in (
        ('>Amethyst</string>', '>Vesper Mobile</string>'),
        ('Amethyst has unexpectedly crashed', 'Vesper Mobile has unexpectedly crashed'),
        ('Amethyst Foreground Service', 'Vesper Mobile Foreground Service'),
        ('Pojav Modpack Installer', 'Vesper Modpack Installer'),
        ('PojavLauncher requires', 'Vesper Mobile requires'),
        ('put PojavLauncher in background mode', 'put Vesper Mobile in background mode'),
    ):
        s = s.replace(old_name, new_name)
    write_xml(strings, s)
    main = root / "app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/fragments/MainMenuFragment.java"
    replace(main, 'mNewsButton.setOnClickListener(v -> Tools.openURL(requireActivity(), Tools.URL_HOME));',
            'mNewsButton.setOnClickListener(v -> Tools.openURL(requireActivity(), "https://github.com/Sondrel-x/Vesper/releases"));')
    replace(main, 'mDiscordButton.setOnClickListener(v -> Tools.openURL(requireActivity(), getString(R.string.discord_invite)));',
            'mDiscordButton.setOnClickListener(v -> Tools.openURL(requireActivity(), "https://github.com/Sondrel-x/Vesper"));')
    replace(main, 'mEditProfileButton.setOnClickListener(v -> mVersionSpinner.openProfileEditor(requireActivity()));',
            'mEditProfileButton.setOnClickListener(v -> mVersionSpinner.openProfileEditor(requireActivity()));\n'
            '        view.findViewById(R.id.vesper_change_skin).setOnClickListener(v -> Tools.openURL(requireActivity(), "https://www.minecraft.net/en-us/msaprofile/mygames/editskin"));\n'
            '        view.findViewById(R.id.vesper_new_profile).setOnClickListener(v ->\n'
            '            Tools.swapFragment(requireActivity(), ProfileTypeSelectFragment.class, ProfileTypeSelectFragment.TAG, null));')
    # MineButton sets its own stock nine-patch in init. The home Play button
    # uses AppCompatButton instead, and other MineButtons get a matching style.
    mine = root / "app_pojavlauncher/src/main/java/com/kdt/mcgui/MineButton.java"
    replace(mine, 'R.drawable.mine_button_background', 'R.drawable.vesper_play')
    replace(mine, 'setTextSize(TypedValue.COMPLEX_UNIT_PX,',
            'setTextColor(0xFF0F191D);\n\t\tsetAllCaps(false);\n\t\tsetTextSize(TypedValue.COMPLEX_UNIT_PX,')


def apply_ios_design(root):
    """Brand the native UIKit launcher without changing JIT or game launch."""
    natives = root / "Natives"
    import shutil
    shutil.copyfile(HERE / "VesperAppearance.h", natives / "VesperAppearance.h")
    def edit(name, pairs):
        path = natives / name
        s = path.read_text()
        if '#import "VesperAppearance.h"' not in s:
            s = '#import "VesperAppearance.h"\n' + s
        for a, b in pairs:
            if a not in s:
                raise ValueError(f"Missing iOS design anchor in {name}: {a}")
            s = s.replace(a, b, 1)
        path.write_text(s)

    edit("LauncherNavigationController.m", [
        ('    [super viewDidLoad];',
         '    [super viewDidLoad];\n    VesperStyleNavigation(self);'),
        ('self.buttonInstallItem.buttonGlassView.backgroundColor = [UIColor colorWithRed:121/255.0 green:56/255.0 blue:162/255.0 alpha:0.5];',
         'self.buttonInstallItem.buttonGlassView.backgroundColor = [VesperAccent() colorWithAlphaComponent:0.22];\n            self.buttonInstallItem.tintColor = VesperAccent();'),
        ('self.buttonInstall.backgroundColor = [UIColor colorWithRed:121/255.0 green:56/255.0 blue:162/255.0 alpha:1.0];',
         'self.buttonInstall.backgroundColor = VesperAccent();'),
        ('self.buttonInstall.layer.cornerRadius = 5;', 'self.buttonInstall.layer.cornerRadius = 11;'),
        ('self.buttonInstall.tintColor = UIColor.whiteColor;', 'self.buttonInstall.tintColor = VesperBackground();'),
        ('self.versionTextField.placeholder = @"Specify version...";', 'self.versionTextField.placeholder = @"Choose profile";'),
    ])
    edit("LauncherMenuViewController.m", [
        ('    [super viewDidLoad];',
         '    [super viewDidLoad];\n    self.overrideUserInterfaceStyle = UIUserInterfaceStyleDark;\n'
         '    self.tableView.backgroundColor = VesperBackground();\n    self.view.tintColor = VesperAccent();\n'
         '    VesperStyleNavigation(self.navigationController);'),
        ('[[UIImageView alloc] initWithImage:[UIImage imageNamed:@"AppLogo"]]',
         '[[UIImageView alloc] initWithImage:[UIImage imageNamed:@"DefaultProfile"]]'),
        ('    [titleView sizeToFit];',
         '    titleView.frame = CGRectMake(0, 0, 36, 36);\n'
         '    titleView.accessibilityLabel = @"Vesper Mobile";\n'
         '    self.navigationItem.title = @"Vesper";'),
    ])
    edit("LauncherProfilesViewController.m", [
        ('self.title = @"Vesper Mobile";', 'self.title = @"Vesper Profiles";'),
        ('self.tableView.keyboardDismissMode = UIScrollViewKeyboardDismissModeInteractive;',
         'self.tableView.keyboardDismissMode = UIScrollViewKeyboardDismissModeInteractive;\n'
         '    self.overrideUserInterfaceStyle = UIUserInterfaceStyleDark;\n'
         '    self.tableView.backgroundColor = VesperBackground();\n'
         '    self.tableView.tintColor = VesperAccent();\n'
         '    self.tableView.tableHeaderView = VesperProfileHeader(self.tableView.bounds.size.width, self, @selector(vesperCreateProfile));'),
        ('- (void)actionCreateFabricProfile {',
         '- (void)vesperChangeSkin {\n'
         '    [UIApplication.sharedApplication openURL:[NSURL URLWithString:@"https://www.minecraft.net/en-us/msaprofile/mygames/editskin"] options:@{} completionHandler:nil];\n'
         '}\n\n- (void)vesperCreateProfile {\n'
         '    NSString *directory = [@"vesper-profiles" stringByAppendingPathComponent:NSUUID.UUID.UUIDString];\n'
         '    [self actionEditProfile:@{@"name":@"", @"gameDir":directory, @"lastVersionId":@"fabric-loader-0.19.5-1.21.11"}];\n'
         '}\n\n- (void)actionCreateFabricProfile {'),
        ('    cell.textLabel.text = profile[@"name"];',
         '    cell.backgroundColor = VesperSurface();\n'
         '    cell.tintColor = VesperAccent();\n'
         '    cell.textLabel.textColor = VesperInk();\n'
         '    cell.detailTextLabel.textColor = VesperMuted();\n'
         '    cell.textLabel.text = profile[@"name"];'),
        ('    UINavigationController *nav = [[UINavigationController alloc] initWithRootViewController:vc];',
         '    UINavigationController *nav = [[UINavigationController alloc] initWithRootViewController:vc];\n'
         '    VesperStyleNavigation(nav);'),
    ])
    edit("LauncherNewsViewController.m", [
        ('self.title = localize(@"News", nil);', 'self.title = @"Vesper Updates";'),
        ('https://wiki.angelauramc.dev/patchnotes/changelogs/IOS.html',
         'https://github.com/Sondrel-x/Vesper/releases'),
    ])
    edit("LauncherSplitViewController.m", [
        ('self.view.backgroundColor = UIColor.systemBackgroundColor;',
         'self.overrideUserInterfaceStyle = UIUserInterfaceStyleDark;\n'
         '    self.view.tintColor = VesperAccent();\n'
         '    self.view.backgroundColor = VesperBackground();'),
    ])


def improve_android_login_diagnostics(root):
    path = root / "app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/fragments/MicrosoftLoginFragment.java"
    replace(path,
        'if (state == null || !state.equals(callback.getQueryParameter("state")) || callback.getQueryParameter("code") == null) return true;',
        'if (state == null || !state.equals(callback.getQueryParameter("state"))) {\n'
        '                    new androidx.appcompat.app.AlertDialog.Builder(requireContext()).setTitle("Vesper sign-in")\n'
        '                        .setMessage("The sign-in session expired or could not be verified. Go back and sign in again.")\n'
        '                        .setPositiveButton("OK",null).show(); return true;\n'
        '                }\n'
        '                if (callback.getQueryParameter("code") == null) {\n'
        '                    String error=callback.getQueryParameter("error");\n'
        '                    if(error==null || !error.matches("[A-Za-z0-9_\\\\-]{1,80}"))error="no_authorization_code";\n'
        '                    new androidx.appcompat.app.AlertDialog.Builder(requireContext()).setTitle("Vesper sign-in")\n'
        '                        .setMessage("Microsoft sign-in did not complete ("+error+"). Go back and retry.")\n'
        '                        .setPositiveButton("OK",null).show(); return true;\n'
        '                }')

    # Match the working desktop client: no optional scope on code redemption,
    # no redirect URI on refresh, and no client secret for a public client.
    auth = root / "app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/authenticator/microsoft/MicrosoftBackgroundLogin.java"
    replace(auth,
        '        String formData = convertToFormData(\n'
        '                "client_id", "588de1f6-0b32-43b0-a17e-69aac35fb4a4",\n'
        '                isRefresh ? "refresh_token" : "code", authcode,\n'
        '                "grant_type", isRefresh ? "refresh_token" : "authorization_code",\n'
        '                "redirect_uri", "http://localhost/",\n'
        '                "scope", "XboxLive.signin offline_access"\n'
        '        );\n\n'
        '        if (!isRefresh) formData += "&" + convertToFormData("code_verifier", verifier);',
        '        if (authcode == null || authcode.isEmpty()) throw new IOException("Missing Microsoft authorization. Sign in again.");\n'
        '        if (!isRefresh && (verifier == null || !verifier.matches("[A-Za-z0-9._~-]{43,128}")))\n'
        '            throw new IOException("Missing or invalid Microsoft login session. Sign in again.");\n'
        '        String formData = isRefresh ? convertToFormData(\n'
        '                "client_id", "588de1f6-0b32-43b0-a17e-69aac35fb4a4",\n'
        '                "grant_type", "refresh_token", "refresh_token", authcode,\n'
        '                "scope", "XboxLive.signin offline_access") : convertToFormData(\n'
        '                "client_id", "588de1f6-0b32-43b0-a17e-69aac35fb4a4",\n'
        '                "grant_type", "authorization_code", "code", authcode,\n'
        '                "redirect_uri", "http://localhost/", "code_verifier", verifier);')
    # Only substitute the first error branch (the Microsoft token request).
    replace(auth,
        '            throw getResponseThrowable(conn);',
        '            try { throw microsoftTokenError(conn, isRefresh); } finally { conn.disconnect(); }')
    replace(auth,
        '    private RuntimeException getResponseThrowable(HttpURLConnection conn) throws IOException {',
        '    private RuntimeException microsoftTokenError(HttpURLConnection conn, boolean refresh) throws IOException {\n'
        '        int status = conn.getResponseCode();\n'
        '        if (status == 429) return new PresentedException(R.string.microsoft_login_retry_later);\n'
        '        String error = "unknown_error";\n'
        '        String aad = "";\n'
        '        // Never log response bodies, raw error descriptions, codes or tokens.\n'
        '        try (java.io.InputStream in = conn.getErrorStream()) {\n'
        '            if (in != null) {\n'
        '                JSONObject body = new JSONObject(Tools.read(in));\n'
        '                String candidate = body.optString("error", "");\n'
        '                if (candidate.matches("[A-Za-z0-9_]{1,64}")) error = candidate;\n'
        '                org.json.JSONArray codes = body.optJSONArray("error_codes");\n'
        '                if (codes != null && codes.length() > 0) {\n'
        '                    String n = codes.optString(0, "");\n'
        '                    if (n.matches("[0-9]{3,10}")) aad = " AADSTS" + n;\n'
        '                }\n'
        '                if (aad.isEmpty()) {\n'
        '                    java.util.regex.Matcher match = java.util.regex.Pattern.compile("AADSTS[0-9]{3,10}").matcher(body.optString("error_description", ""));\n'
        '                    if (match.find()) aad = " " + match.group();\n'
        '                }\n'
        '            }\n'
        '        } catch (Exception ignored) { /* keep sanitized fallback */ }\n'
        '        String advice = "Please send this error code to Vesper support.";\n'
        '        if ("invalid_grant".equals(error)) advice = refresh ? "Saved sign-in expired. Add your Microsoft account again." : "Sign in again to obtain a fresh authorization code.";\n'
        '        if ("invalid_client".equals(error) || aad.contains("7000218")) advice = "Vesper public-client registration needs checking. Contact Vesper support.";\n'
        '        return new RuntimeException("Vesper Microsoft " + (refresh ? "refresh" : "sign-in") + " failed (HTTP " + status + ", " + error + aad + "). " + advice);\n'
        '    }\n\n'
        '    private RuntimeException getResponseThrowable(HttpURLConnection conn) throws IOException {')
    replace(path,
        '.appendQueryParameter("code_challenge_method", "S256").build().toString());',
        '.appendQueryParameter("code_challenge_method", "S256")\n'
        '                    .appendQueryParameter("prompt", "select_account").build().toString());')
