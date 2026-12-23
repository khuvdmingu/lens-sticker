"""아이폰 앱의 Xcode 프로젝트 파일을 만든다 (맥이 없어도, 다른 도구 없이).

  python tools/ios_project.py          ios/LensSticker.xcodeproj 를 다시 만든다
  python tools/ios_project.py --check  지금 파일 목록과 맞는지만 본다 (Actions 에서 씀)

ios/App, ios/Shared, ios/Widget, ios/Core/Sources 에 파일을 더하거나 지우면 다시 돌리고 함께 커밋한다.
"""
import hashlib
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent / "ios"
OUT = ROOT / "LensSticker.xcodeproj"
BUNDLE = "com.khuvdmingu.lenssticker"
VERSION = "0.1.0"


def uid(key: str) -> str:
    return hashlib.md5(("lens/" + key).encode()).hexdigest()[:24].upper()


def q(s: str) -> str:
    return '"' + s.replace("\\", "\\\\").replace('"', '\\"').replace("\n", "\\n") + '"'


def settings(d: dict) -> str:
    return "".join("\t\t\t\t%s = %s;\n" % (k, q(v)) for k, v in sorted(d.items()))



def swift(*bases):
    return sorted(p.relative_to(ROOT).as_posix() for b in bases for p in (ROOT / b).rglob("*.swift"))


# Shared 는 앱과 위젯이 같이 쓴다. 위젯은 색과 글자 모양(Kit)과 규칙(Core)도 앱의 것을 그대로 쓴다
SOURCES = swift("App", "Shared", "Core/Sources")
WIDGET_SOURCES = swift("Widget", "Shared", "Core/Sources") + ["App/UI/Kit.swift"]
RESOURCES = ["App/Assets.xcassets", "Support/silence.wav"]
PLAIN = ["Support/Info.plist", "Support/Widget-Info.plist", "Support/Group.entitlements"]
TYPES = {".swift": "sourcecode.swift", ".xcassets": "folder.assetcatalog", ".wav": "audio.wav", ".plist": "text.plist.xml", ".entitlements": "text.plist.entitlements"}

COMMON = {
    "ALWAYS_SEARCH_USER_PATHS": "NO",
    "CLANG_ENABLE_MODULES": "YES",
    "CLANG_ENABLE_OBJC_ARC": "YES",
    "ENABLE_USER_SCRIPT_SANDBOXING": "NO",
    "IPHONEOS_DEPLOYMENT_TARGET": "16.0",
    "SDKROOT": "iphoneos",
    "SWIFT_VERSION": "5.0",
}
DEBUG = dict(COMMON, DEBUG_INFORMATION_FORMAT="dwarf", ENABLE_TESTABILITY="YES", GCC_OPTIMIZATION_LEVEL="0", ONLY_ACTIVE_ARCH="YES",
             SWIFT_ACTIVE_COMPILATION_CONDITIONS="DEBUG", SWIFT_OPTIMIZATION_LEVEL="-Onone")
RELEASE = dict(COMMON, SWIFT_COMPILATION_MODE="wholemodule", SWIFT_OPTIMIZATION_LEVEL="-O", VALIDATE_PRODUCT="YES")
TARGET = {
    "ASSETCATALOG_COMPILER_APPICON_NAME": "AppIcon",
    "CODE_SIGN_ENTITLEMENTS": "Support/Group.entitlements",
    "CODE_SIGN_STYLE": "Automatic",
    "CURRENT_PROJECT_VERSION": "1",
    "GENERATE_INFOPLIST_FILE": "NO",
    "INFOPLIST_FILE": "Support/Info.plist",
    "LD_RUNPATH_SEARCH_PATHS": "$(inherited) @executable_path/Frameworks",
    "MARKETING_VERSION": VERSION,
    "PRODUCT_BUNDLE_IDENTIFIER": BUNDLE,
    "PRODUCT_NAME": "$(TARGET_NAME)",
    "TARGETED_DEVICE_FAMILY": "1",
}
# 단추 달린 위젯은 iOS 17 부터다. 앱은 그대로 iOS 16 에서도 돌고, 거기서는 위젯만 안 보인다
WIDGET = dict(
    {k: v for k, v in TARGET.items() if k != "ASSETCATALOG_COMPILER_APPICON_NAME"},
    APPLICATION_EXTENSION_API_ONLY="YES",
    INFOPLIST_FILE="Support/Widget-Info.plist",
    IPHONEOS_DEPLOYMENT_TARGET="17.0",
    LD_RUNPATH_SEARCH_PATHS="$(inherited) @executable_path/Frameworks @executable_path/../../Frameworks",
    PRODUCT_BUNDLE_IDENTIFIER=BUNDLE + ".widget",
    SKIP_INSTALL="YES",
    SWIFT_ACTIVE_COMPILATION_CONDITIONS="$(inherited) WIDGET",
)
ROUTE = 'python3 "$SRCROOT/../tools/ios_route.py" "$TARGET_BUILD_DIR/$UNLOCALIZED_RESOURCES_FOLDER_PATH/route.json"\n'


def project() -> str:
    files = sorted(set(SOURCES + WIDGET_SOURCES)) + RESOURCES + PLAIN
    o = ["// !$*UTF8*$!\n{\n\tarchiveVersion = 1;\n\tclasses = {\n\t};\n\tobjectVersion = 56;\n\tobjects = {\n"]

    def obj(key, body):
        o.append("\t\t%s = {\n%s\t\t};\n" % (uid(key), body))

    def ids(keys):
        return "(\n" + "".join("\t\t\t\t%s,\n" % uid(k) for k in keys) + "\t\t\t)"

    for f in SOURCES + RESOURCES:
        obj("build/" + f, "\t\t\tisa = PBXBuildFile;\n\t\t\tfileRef = %s;\n" % uid("file/" + f))
    for f in WIDGET_SOURCES:
        obj("wbuild/" + f, "\t\t\tisa = PBXBuildFile;\n\t\t\tfileRef = %s;\n" % uid("file/" + f))
    obj("embed/widget", "\t\t\tisa = PBXBuildFile;\n\t\t\tfileRef = %s;\n\t\t\tsettings = {\n\t\t\t\tATTRIBUTES = (\n\t\t\t\t\tRemoveHeadersOnCopy,\n\t\t\t\t);\n\t\t\t};\n" % uid("wproduct"))
    for f in files:
        p = Path(f)
        obj("file/" + f, "\t\t\tisa = PBXFileReference;\n\t\t\tlastKnownFileType = %s;\n\t\t\tpath = %s;\n\t\t\tsourceTree = \"<group>\";\n" % (TYPES[p.suffix], q(p.name)))
    obj("product", "\t\t\tisa = PBXFileReference;\n\t\t\texplicitFileType = wrapper.application;\n\t\t\tincludeInIndex = 0;\n\t\t\tpath = LensSticker.app;\n\t\t\tsourceTree = BUILT_PRODUCTS_DIR;\n")
    obj("wproduct", "\t\t\tisa = PBXFileReference;\n\t\t\texplicitFileType = \"wrapper.app-extension\";\n\t\t\tincludeInIndex = 0;\n\t\t\tpath = LensStickerWidget.appex;\n\t\t\tsourceTree = BUILT_PRODUCTS_DIR;\n")

    # 폴더 구조 그대로
    dirs = {"": []}
    for f in files:
        parts = f.split("/")
        for i in range(1, len(parts)):
            d, up = "/".join(parts[:i]), "/".join(parts[:i - 1])
            if d not in dirs:
                dirs[d] = []
                dirs[up].append("group/" + d)
        dirs["/".join(parts[:-1])].append("file/" + f)
    dirs[""].append("group/products")
    for d, kids in dirs.items():
        name = "\t\t\tpath = %s;\n" % q(d.split("/")[-1]) if d else ""
        obj("group/" + d, "\t\t\tisa = PBXGroup;\n\t\t\tchildren = %s;\n%s\t\t\tsourceTree = \"<group>\";\n" % (ids(kids), name))
    obj("group/products", "\t\t\tisa = PBXGroup;\n\t\t\tchildren = %s;\n\t\t\tname = Products;\n\t\t\tsourceTree = \"<group>\";\n" % ids(["product", "wproduct"]))

    def phase(key, isa, members, extra=""):
        obj(key, "\t\t\tisa = %s;\n\t\t\tbuildActionMask = 2147483647;\n\t\t\tfiles = %s;\n%s\t\t\trunOnlyForDeploymentPostprocessing = 0;\n" % (isa, ids(members), extra))

    phase("sources", "PBXSourcesBuildPhase", ["build/" + f for f in SOURCES])
    phase("frameworks", "PBXFrameworksBuildPhase", [])
    phase("resources", "PBXResourcesBuildPhase", ["build/" + f for f in RESOURCES])
    phase("route", "PBXShellScriptBuildPhase", [],
          "\t\t\talwaysOutOfDate = 1;\n\t\t\tinputPaths = (\n\t\t\t);\n\t\t\tname = %s;\n\t\t\toutputPaths = (\n\t\t\t);\n\t\t\tshellPath = /bin/sh;\n\t\t\tshellScript = %s;\n"
          % (q("회사 기본 경로 넣기"), q(ROUTE)))

    phase("wsources", "PBXSourcesBuildPhase", ["wbuild/" + f for f in WIDGET_SOURCES])
    phase("wframeworks", "PBXFrameworksBuildPhase", [])
    phase("wresources", "PBXResourcesBuildPhase", [])
    phase("embed", "PBXCopyFilesBuildPhase", ["embed/widget"],
          "\t\t\tdstPath = \"\";\n\t\t\tdstSubfolderSpec = 13;\n\t\t\tname = \"Embed Foundation Extensions\";\n")
    obj("proxy", "\t\t\tisa = PBXContainerItemProxy;\n\t\t\tcontainerPortal = %s;\n\t\t\tproxyType = 1;\n\t\t\tremoteGlobalIDString = %s;\n\t\t\tremoteInfo = LensStickerWidget;\n" % (uid("project"), uid("wtarget")))
    obj("needs", "\t\t\tisa = PBXTargetDependency;\n\t\t\ttarget = %s;\n\t\t\ttargetProxy = %s;\n" % (uid("wtarget"), uid("proxy")))
    obj("wtarget", "\t\t\tisa = PBXNativeTarget;\n\t\t\tbuildConfigurationList = %s;\n\t\t\tbuildPhases = %s;\n\t\t\tbuildRules = (\n\t\t\t);\n\t\t\tdependencies = (\n\t\t\t);\n\t\t\tname = LensStickerWidget;\n\t\t\tproductName = LensStickerWidget;\n\t\t\tproductReference = %s;\n\t\t\tproductType = \"com.apple.product-type.app-extension\";\n"
        % (uid("configs/wtarget"), ids(["wsources", "wframeworks", "wresources"]), uid("wproduct")))
    obj("target", "\t\t\tisa = PBXNativeTarget;\n\t\t\tbuildConfigurationList = %s;\n\t\t\tbuildPhases = %s;\n\t\t\tbuildRules = (\n\t\t\t);\n\t\t\tdependencies = %s;\n\t\t\tname = LensSticker;\n\t\t\tproductName = LensSticker;\n\t\t\tproductReference = %s;\n\t\t\tproductType = \"com.apple.product-type.application\";\n"
        % (uid("configs/target"), ids(["sources", "frameworks", "resources", "route", "embed"]), ids(["needs"]), uid("product")))
    obj("project", "\t\t\tisa = PBXProject;\n\t\t\tattributes = {\n\t\t\t\tBuildIndependentTargetsInParallel = 1;\n\t\t\t\tLastUpgradeCheck = 1600;\n\t\t\t};\n\t\t\tbuildConfigurationList = %s;\n\t\t\tcompatibilityVersion = \"Xcode 14.0\";\n\t\t\tdevelopmentRegion = ko;\n\t\t\thasScannedForEncodings = 0;\n\t\t\tknownRegions = (\n\t\t\t\tko,\n\t\t\t\tBase,\n\t\t\t);\n\t\t\tmainGroup = %s;\n\t\t\tproductRefGroup = %s;\n\t\t\tprojectDirPath = \"\";\n\t\t\tprojectRoot = \"\";\n\t\t\ttargets = %s;\n"
        % (uid("configs/project"), uid("group/"), uid("group/products"), ids(["target", "wtarget"])))
    for owner, pair in (("project", (DEBUG, RELEASE)), ("target", (TARGET, TARGET)), ("wtarget", (WIDGET, WIDGET))):
        for name, st in zip(("Debug", "Release"), pair):
            obj("config/%s/%s" % (owner, name), "\t\t\tisa = XCBuildConfiguration;\n\t\t\tbuildSettings = {\n%s\t\t\t};\n\t\t\tname = %s;\n" % (settings(st), name))
        obj("configs/" + owner, "\t\t\tisa = XCConfigurationList;\n\t\t\tbuildConfigurations = %s;\n\t\t\tdefaultConfigurationIsVisible = 0;\n\t\t\tdefaultConfigurationName = Release;\n"
            % ids(["config/%s/Debug" % owner, "config/%s/Release" % owner]))
    o.append("\t};\n\trootObject = %s;\n}\n" % uid("project"))
    return "".join(o)


def scheme() -> str:
    ref = ('<BuildableReference BuildableIdentifier = "primary" BlueprintIdentifier = "%s" BuildableName = "LensSticker.app" '
           'BlueprintName = "LensSticker" ReferencedContainer = "container:LensSticker.xcodeproj"></BuildableReference>') % uid("target")
    run = '<BuildableProductRunnable runnableDebuggingMode = "0">%s</BuildableProductRunnable>' % ref
    return """<?xml version="1.0" encoding="UTF-8"?>
<Scheme LastUpgradeVersion = "1600" version = "1.7">
   <BuildAction parallelizeBuildables = "YES" buildImplicitDependencies = "YES">
      <BuildActionEntries>
         <BuildActionEntry buildForTesting = "YES" buildForRunning = "YES" buildForProfiling = "YES" buildForArchiving = "YES" buildForAnalyzing = "YES">
            %s
         </BuildActionEntry>
      </BuildActionEntries>
   </BuildAction>
   <LaunchAction buildConfiguration = "Debug" selectedDebuggerIdentifier = "Xcode.DebuggerFoundation.Debugger.LLDB" selectedLauncherIdentifier = "Xcode.DebuggerFoundation.Launcher.LLDB" launchStyle = "0" useCustomWorkingDirectory = "NO" ignoresPersistentStateOnLaunch = "NO" debugDocumentVersioning = "YES" debugServiceExtension = "internal" allowLocationSimulation = "YES">
      %s
   </LaunchAction>
   <ProfileAction buildConfiguration = "Release" shouldUseLaunchSchemeArgsEnv = "YES" savedToolIdentifier = "" useCustomWorkingDirectory = "NO" debugDocumentVersioning = "YES">
      %s
   </ProfileAction>
   <AnalyzeAction buildConfiguration = "Debug"></AnalyzeAction>
   <ArchiveAction buildConfiguration = "Release" revealArchiveInOrganizer = "YES"></ArchiveAction>
</Scheme>
""" % (ref, run, run)


want = {OUT / "project.pbxproj": project(), OUT / "xcshareddata/xcschemes/LensSticker.xcscheme": scheme()}
if "--check" in sys.argv:
    bad = [p.name for p, t in want.items() if not p.exists() or p.read_text(encoding="utf-8") != t]
    if bad:
        sys.exit("파일 목록과 안 맞아요: %s. python tools/ios_project.py 를 돌리고 커밋해 주세요." % ", ".join(bad))
    print("프로젝트 파일이 맞아요 (앱 소스 %d개, 위젯 소스 %d개)" % (len(SOURCES), len(WIDGET_SOURCES)))
else:
    for p, t in want.items():
        p.parent.mkdir(parents=True, exist_ok=True)
        with open(p, "w", encoding="utf-8", newline="\n") as f:
            f.write(t)
    print("만들었어요: 앱 소스 %d개, 위젯 소스 %d개" % (len(SOURCES), len(WIDGET_SOURCES)))
