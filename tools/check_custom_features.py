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
             "binding/video/DecoderOutputQueue.java"]]
    files.append(ROOT / "tools/tests/FeatureChecks.java")
    files.append(ROOT / "tools/tests/SessionLifecycleChecks.java")
    output = ROOT / "build/custom-feature-checks"
    output.mkdir(parents=True, exist_ok=True)
    subprocess.run([javac, "-encoding", "UTF-8", "-d", str(output), *map(str, files)], check=True)
    subprocess.run([java, "-cp", str(output), "com.limelight.binding.video.FeatureChecks"], check=True)
    subprocess.run([java, "-cp", str(output), "SessionLifecycleChecks"], check=True)


if __name__ == "__main__":
    check_resources()
    check_java()
