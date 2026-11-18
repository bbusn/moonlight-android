"""Check custom feature contracts with the existing JDK; installs no dependencies."""
from pathlib import Path
import os
import re
import shutil
import subprocess
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
RES = ROOT / "app/src/main/res"
ANDROID = "{http://schemas.android.com/apk/res/android}"


def resources(locale):
    result = {}
    for file in (RES / locale).glob("*.xml"):
        for element in ET.parse(file).getroot():
            if element.tag == "string":
                name = element.attrib["name"]
                assert name not in result, f"Duplicate {locale} string: {name}"
                result[name] = "".join(element.itertext())
    return result


def check_resources():
    base, french = resources("values"), resources("values-fr")
    tree = ET.parse(RES / "xml/preferences.xml").getroot()
    categories = [e for e in tree if e.tag == "PreferenceCategory"
                  and e.attrib.get(ANDROID + "key") != "category_performance"]
    assert [french[e.attrib[ANDROID + "title"].split("/")[1]] for e in categories] == [
        "Interface", "Vidéo", "Audio", "Manette", "Souris", "Tactile"]
    assert tree[0].attrib[ANDROID + "key"] == "category_performance"
    assert tree[0].find("com.limelight.preferences.PerformancePreference") is not None
    keys = [e.attrib[ANDROID + "key"] for e in tree.iter() if ANDROID + "key" in e.attrib]
    assert len(keys) == len(set(keys)), "Duplicate preference keys"
    for e in tree.iter():
        dependency = e.attrib.get(ANDROID + "dependency")
        assert not dependency or dependency in keys, f"Missing dependency {dependency}"
    original = subprocess.check_output(["git", "show", "HEAD:app/src/main/res/xml/preferences.xml"], cwd=ROOT)
    old = ET.fromstring(original)
    old_keys = {e.attrib[ANDROID + "key"] for e in old.iter()
                if e.tag != "PreferenceCategory" and ANDROID + "key" in e.attrib}
    assert old_keys <= set(keys), f"Lost preferences: {old_keys - set(keys)}"
    # Resolve settings labels, dropdown entries, and dynamically constructed summaries.
    sources = [(RES / "xml/preferences.xml").read_text(encoding="utf-8"),
               (RES / "values/arrays.xml").read_text(encoding="utf-8"),
               (RES / "layout/preference_performance.xml").read_text(encoding="utf-8")]
    for file in (ROOT / "app/src/main/java/com/limelight/preferences").glob("*.java"):
        sources.append(file.read_text(encoding="utf-8"))
    references = set()
    for source in sources:
        references.update(re.findall(r"@string/(\w+)|R\.string\.(\w+)", source))
    names = {a or b for a, b in references}
    assert names <= base.keys(), f"Missing base strings: {names - base.keys()}"
    assert names <= french.keys(), f"Untranslated French settings: {names - french.keys()}"
    for name in names:
        assert "\ufffd" not in french[name] and "??" not in french[name], f"Damaged UTF-8: {name}"
        placeholders = lambda value: sorted(re.findall(r"%\d+\$[.\d]*[sdf]", value))
        assert placeholders(base[name]) == placeholders(french[name]), f"Format mismatch: {name}"
    print(f"Passed resource checks: six categories, {len(old_keys)} preserved settings, {len(names)} French labels/summaries.")

    expected = {e.attrib['name'] for file in ['floating_menu_strings.xml', 'stream_error_strings.xml']
                for e in ET.parse(RES / 'values' / file).getroot()}
    catalogs = [p for p in RES.glob('values*') if (p / 'strings.xml').exists()]
    for catalog in catalogs:
        translated = resources(catalog.name)
        assert expected <= translated.keys(), f"Untranslated floating menu in {catalog.name}"
        assert all(translated[k].strip() for k in expected), f"Empty menu label in {catalog.name}"
        assert all('?' not in translated[k] and '\ufffd' not in translated[k] for k in expected), f"Damaged menu translation in {catalog.name}"
    print(f"Passed menu/error translations: {len(expected)} strings in {len(catalogs)} catalogs.")


def check_java():
    java_home = os.environ.get("JAVA_HOME")
    jdk = Path(java_home) / "bin" if java_home else Path(r"C:\Program Files\Android\Android Studio\jbr\bin")
    javac = str(jdk / "javac.exe") if (jdk / "javac.exe").exists() else shutil.which("javac")
    java = str(jdk / "java.exe") if (jdk / "java.exe").exists() else shutil.which("java")
    assert javac and java, "Set JAVA_HOME to the existing JDK"
    source = ROOT / "app/src/main/java/com/limelight"
    files = [source / f for f in ["HostCursorController.java", "HostShortcuts.java", "ui/TouchMode.java", "ui/FloatingPosition.java", "nvstream/input/KeyboardPacket.java",
             "nvstream/HostSessionLifecycle.java", "preferences/PerformanceEstimate.java", "binding/video/StreamStatsSnapshot.java",
             "binding/video/DecoderOutputQueue.java", "binding/video/FramePacing.java", "preferences/PerformancePresets.java"]]
    files.append(ROOT / "tools/tests/FeatureChecks.java")
    files.append(ROOT / "tools/tests/SessionLifecycleChecks.java")
    files.append(ROOT / "tools/tests/PresetChecks.java")
    output = ROOT / "build/custom-feature-checks"
    output.mkdir(parents=True, exist_ok=True)
    subprocess.run([javac, "-encoding", "UTF-8", "-d", str(output), *map(str, files)], check=True)
    subprocess.run([java, "-cp", str(output), "com.limelight.binding.video.FeatureChecks"], check=True)
    subprocess.run([java, "-cp", str(output), "SessionLifecycleChecks"], check=True)
    subprocess.run([java, "-cp", str(output), "PresetChecks"], check=True)
    check_modes(subprocess.check_output([java, "-cp", str(output), "PresetChecks", "keys"], text=True).split())


def check_modes(decided):
    """Every setting a mode decides is on the screen with its effect symbol, and nothing else carries one."""
    tree = ET.parse(RES / "xml/preferences.xml").getroot()
    effects = (ROOT / "app/src/main/java/com/limelight/preferences/SettingEffects.java").read_text(encoding="utf-8")
    with_symbol = set(re.findall(r'case "(\w+)":', effects))
    on_screen = {}
    for category in tree:
        for e in category:
            on_screen[e.attrib.get(ANDROID + "key")] = (e.tag, category.attrib.get(ANDROID + "key"))
    assert len(decided) == len(set(decided)), "A setting is decided twice"
    for key in decided:
        assert key in on_screen, f"A mode decides {key}, which is not on the screen"
        tag, category = on_screen[key]
        assert tag.split(".")[-1] in ("EffectListPreference", "EffectCheckBoxPreference", "SeekBarPreference"), f"{key} cannot show a symbol"
        assert key in with_symbol, f"{key} has no effect symbol"
        assert category in ("category_video_settings", "category_audio_settings"), f"{key} is outside Video and Audio"
    assert with_symbol == set(decided), f"Symbol without a mode value, or the reverse: {with_symbol ^ set(decided)}"
    layout = (RES / "layout/preference_performance.xml").read_text(encoding="utf-8")
    buttons = re.findall(r'android:id="@\+id/(mode_\w+)"', layout)
    assert buttons == ["mode_turbo", "mode_performance", "mode_quality", "mode_max_quality", "mode_custom"], buttons
    assert layout.index("performance_gauge") < layout.index("performance_modes"), "The modes go under the gauge"
    assert "category_data_saving" not in (RES / "xml/preferences.xml").read_text(encoding="utf-8")
    print(f"Passed mode checks: {len(decided)} settings decided by the modes, each with its symbol; five buttons under the gauge.")


if __name__ == "__main__":
    check_resources()
    check_java()
