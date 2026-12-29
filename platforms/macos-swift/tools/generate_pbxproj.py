#!/usr/bin/env python3
"""Generates SolarMac.xcodeproj/project.pbxproj for Solar for macOS 6.0.0.

Run from the project root:  python3 tools/generate_pbxproj.py
The app target `Solar` compiles every file under Sources/SolarCore and Sources/SolarApp,
bundles SolarMac/Assets.xcassets and uses SolarMac/Info.plist + SolarMac/Solar.entitlements.
Tests/SolarCoreTests is referenced for navigation (it is built by SwiftPM: `swift test`).
"""
import hashlib
import os

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
os.chdir(ROOT)

swift_files = []
for base in ("Sources/SolarCore", "Sources/SolarApp"):
    for f in sorted(os.listdir(base)):
        if f.endswith(".swift"):
            swift_files.append(os.path.join(base, f))
test_files = [os.path.join("Tests/SolarCoreTests", f) for f in sorted(os.listdir("Tests/SolarCoreTests")) if f.endswith(".swift")]


def guid(key):
    return hashlib.md5(key.encode()).hexdigest()[:24].upper()


ids = {k: guid(k) for k in [
    "project", "main_group", "products_group", "src_group", "core_group", "app_group", "tests_group",
    "solarmac_group", "assets_ref", "assets_build", "info_ref", "ent_ref", "target", "product_ref",
    "sources_phase", "frameworks_phase", "resources_phase", "proj_cfg_list", "target_cfg_list",
    "proj_debug", "proj_release", "target_debug", "target_release",
]}

file_refs = []
build_files = []
for path in swift_files:
    fid = guid("file:" + path)
    bid = guid("build:" + path)
    file_refs.append((fid, path, os.path.basename(path)))
    build_files.append((bid, path, fid))
test_refs = [(guid("file:" + p), p, os.path.basename(p)) for p in test_files]


def q(s):
    return '"' + s.replace("\\", "\\\\").replace('"', '\\"') + '"'


L = []
add = L.append
add("// !$*UTF8*$!")
add("{")
add("\tarchiveVersion = 1;")
add("\tclasses = {")
add("\t};")
add("\tobjectVersion = 56;")
add("\tobjects = {")
add("")
add("/* Begin PBXBuildFile section */")
for bid, path, fid in build_files:
    add(f"\t\t{bid} /* {os.path.basename(path)} in Sources */ = {{isa = PBXBuildFile; fileRef = {fid} /* {os.path.basename(path)} */; }};")
add(f"\t\t{ids['assets_build']} /* Assets.xcassets in Resources */ = {{isa = PBXBuildFile; fileRef = {ids['assets_ref']} /* Assets.xcassets */; }};")
add("/* End PBXBuildFile section */")
add("")
add("/* Begin PBXFileReference section */")
add(f"\t\t{ids['product_ref']} /* Solar.app */ = {{isa = PBXFileReference; explicitFileType = wrapper.application; includeInIndex = 0; path = Solar.app; sourceTree = BUILT_PRODUCTS_DIR; }};")
for fid, path, name in file_refs + test_refs:
    add(f"\t\t{fid} /* {name} */ = {{isa = PBXFileReference; lastKnownFileType = sourcecode.swift; path = {q(name)}; sourceTree = \"<group>\"; }};")
add(f"\t\t{ids['assets_ref']} /* Assets.xcassets */ = {{isa = PBXFileReference; lastKnownFileType = folder.assetcatalog; path = Assets.xcassets; sourceTree = \"<group>\"; }};")
add(f"\t\t{ids['info_ref']} /* Info.plist */ = {{isa = PBXFileReference; lastKnownFileType = text.plist.xml; path = Info.plist; sourceTree = \"<group>\"; }};")
add(f"\t\t{ids['ent_ref']} /* Solar.entitlements */ = {{isa = PBXFileReference; lastKnownFileType = text.plist.entitlements; path = Solar.entitlements; sourceTree = \"<group>\"; }};")
add("/* End PBXFileReference section */")
add("")
add("/* Begin PBXFrameworksBuildPhase section */")
add(f"\t\t{ids['frameworks_phase']} /* Frameworks */ = {{")
add("\t\t\tisa = PBXFrameworksBuildPhase;")
add("\t\t\tbuildActionMask = 2147483647;")
add("\t\t\tfiles = (")
add("\t\t\t);")
add("\t\t\trunOnlyForDeploymentPostprocessing = 0;")
add("\t\t};")
add("/* End PBXFrameworksBuildPhase section */")
add("")
add("/* Begin PBXGroup section */")


def group(gid, name=None, path=None, children=()):
    add(f"\t\t{gid} = {{")
    add("\t\t\tisa = PBXGroup;")
    add("\t\t\tchildren = (")
    for c in children:
        add(f"\t\t\t\t{c},")
    add("\t\t\t);")
    if name is not None:
        add(f"\t\t\tname = {q(name)};")
    if path is not None:
        add(f"\t\t\tpath = {q(path)};")
    add("\t\t\tsourceTree = \"<group>\";")
    add("\t\t};")


core_children = [f"{fid} /* {name} */" for fid, path, name in file_refs if path.startswith("Sources/SolarCore")]
app_children = [f"{fid} /* {name} */" for fid, path, name in file_refs if path.startswith("Sources/SolarApp")]
test_children = [f"{fid} /* {name} */" for fid, path, name in test_refs]

group(ids["main_group"], children=[
    f"{ids['src_group']} /* Sources */", f"{ids['tests_group']} /* Tests */",
    f"{ids['solarmac_group']} /* SolarMac */", f"{ids['products_group']} /* Products */",
])
group(ids["products_group"], name="Products", children=[f"{ids['product_ref']} /* Solar.app */"])
group(ids["src_group"], path="Sources", children=[f"{ids['core_group']} /* SolarCore */", f"{ids['app_group']} /* SolarApp */"])
group(ids["core_group"], path="SolarCore", children=core_children)
group(ids["app_group"], path="SolarApp", children=app_children)
group(ids["tests_group"], name="Tests", path="Tests", children=[f"{guid('tests_inner_group')} /* SolarCoreTests */"])
group(guid("tests_inner_group"), path="SolarCoreTests", children=test_children)
# The Tests group is at the repo root; its child group is under Tests/.
group(ids["solarmac_group"], path="SolarMac", children=[
    f"{ids['assets_ref']} /* Assets.xcassets */", f"{ids['info_ref']} /* Info.plist */", f"{ids['ent_ref']} /* Solar.entitlements */",
])
add("/* End PBXGroup section */")
add("")
add("/* Begin PBXNativeTarget section */")
add(f"\t\t{ids['target']} /* Solar */ = {{")
add("\t\t\tisa = PBXNativeTarget;")
add(f"\t\t\tbuildConfigurationList = {ids['target_cfg_list']} /* Build configuration list for PBXNativeTarget \"Solar\" */;")
add("\t\t\tbuildPhases = (")
add(f"\t\t\t\t{ids['sources_phase']} /* Sources */,")
add(f"\t\t\t\t{ids['frameworks_phase']} /* Frameworks */,")
add(f"\t\t\t\t{ids['resources_phase']} /* Resources */,")
add("\t\t\t);")
add("\t\t\tbuildRules = (")
add("\t\t\t);")
add("\t\t\tdependencies = (")
add("\t\t\t);")
add("\t\t\tname = Solar;")
add("\t\t\tproductName = Solar;")
add(f"\t\t\tproductReference = {ids['product_ref']} /* Solar.app */;")
add("\t\t\tproductType = \"com.apple.product-type.application\";")
add("\t\t};")
add("/* End PBXNativeTarget section */")
add("")
add("/* Begin PBXProject section */")
add(f"\t\t{ids['project']} /* Project object */ = {{")
add("\t\t\tisa = PBXProject;")
add("\t\t\tattributes = {")
add("\t\t\t\tBuildIndependentTargetsInParallel = 1;")
add("\t\t\t\tLastSwiftUpdateCheck = 2600;")
add("\t\t\t\tLastUpgradeCheck = 2600;")
add("\t\t\t\tTargetAttributes = {")
add(f"\t\t\t\t\t{ids['target']} = {{")
add("\t\t\t\t\t\tCreatedOnToolsVersion = 26.0;")
add("\t\t\t\t\t};")
add("\t\t\t\t};")
add("\t\t\t};")
add(f"\t\t\tbuildConfigurationList = {ids['proj_cfg_list']} /* Build configuration list for PBXProject \"SolarMac\" */;")
add("\t\t\tcompatibilityVersion = \"Xcode 15.0\";")
add("\t\t\tdevelopmentRegion = en;")
add("\t\t\thasScannedForEncodings = 0;")
add("\t\t\tknownRegions = (")
add("\t\t\t\ten,")
add("\t\t\t\tBase,")
add("\t\t\t);")
add(f"\t\t\tmainGroup = {ids['main_group']};")
add(f"\t\t\tproductRefGroup = {ids['products_group']} /* Products */;")
add("\t\t\tprojectDirPath = \"\";")
add("\t\t\tprojectRoot = \"\";")
add("\t\t\ttargets = (")
add(f"\t\t\t\t{ids['target']} /* Solar */,")
add("\t\t\t);")
add("\t\t};")
add("/* End PBXProject section */")
add("")
add("/* Begin PBXResourcesBuildPhase section */")
add(f"\t\t{ids['resources_phase']} /* Resources */ = {{")
add("\t\t\tisa = PBXResourcesBuildPhase;")
add("\t\t\tbuildActionMask = 2147483647;")
add("\t\t\tfiles = (")
add(f"\t\t\t\t{ids['assets_build']} /* Assets.xcassets in Resources */,")
add("\t\t\t);")
add("\t\t\trunOnlyForDeploymentPostprocessing = 0;")
add("\t\t};")
add("/* End PBXResourcesBuildPhase section */")
add("")
add("/* Begin PBXSourcesBuildPhase section */")
add(f"\t\t{ids['sources_phase']} /* Sources */ = {{")
add("\t\t\tisa = PBXSourcesBuildPhase;")
add("\t\t\tbuildActionMask = 2147483647;")
add("\t\t\tfiles = (")
for bid, path, fid in build_files:
    add(f"\t\t\t\t{bid} /* {os.path.basename(path)} in Sources */,")
add("\t\t\t);")
add("\t\t\trunOnlyForDeploymentPostprocessing = 0;")
add("\t\t};")
add("/* End PBXSourcesBuildPhase section */")
add("")
add("/* Begin XCBuildConfiguration section */")
common = """\t\t\t\tALWAYS_SEARCH_USER_PATHS = NO;
\t\t\t\tCLANG_ANALYZER_NONNULL = YES;
\t\t\t\tCLANG_CXX_LANGUAGE_STANDARD = "gnu++20";
\t\t\t\tCLANG_ENABLE_MODULES = YES;
\t\t\t\tCLANG_ENABLE_OBJC_ARC = YES;
\t\t\t\tCLANG_ENABLE_OBJC_WEAK = YES;
\t\t\t\tCLANG_WARN_BOOL_CONVERSION = YES;
\t\t\t\tCLANG_WARN_CONSTANT_CONVERSION = YES;
\t\t\t\tCLANG_WARN_DOCUMENTATION_COMMENTS = YES;
\t\t\t\tCLANG_WARN_EMPTY_BODY = YES;
\t\t\t\tCLANG_WARN_ENUM_CONVERSION = YES;
\t\t\t\tCLANG_WARN_INT_CONVERSION = YES;
\t\t\t\tCLANG_WARN_UNREACHABLE_CODE = YES;
\t\t\t\tCOPY_PHASE_STRIP = NO;
\t\t\t\tENABLE_STRICT_OBJC_MSGSEND = YES;
\t\t\t\tGCC_C_LANGUAGE_STANDARD = gnu17;
\t\t\t\tGCC_NO_COMMON_BLOCKS = YES;
\t\t\t\tGCC_WARN_64_TO_32_BIT_CONVERSION = YES;
\t\t\t\tGCC_WARN_ABOUT_RETURN_TYPE = YES_ERROR;
\t\t\t\tGCC_WARN_UNDECLARED_SELECTOR = YES;
\t\t\t\tGCC_WARN_UNINITIALIZED_AUTOS = YES_AGGRESSIVE;
\t\t\t\tGCC_WARN_UNUSED_FUNCTION = YES;
\t\t\t\tGCC_WARN_UNUSED_VARIABLE = YES;
\t\t\t\tLOCALIZATION_PREFERS_STRING_CATALOGS = YES;
\t\t\t\tMACOSX_DEPLOYMENT_TARGET = 15.0;
\t\t\t\tMTL_FAST_MATH = YES;
\t\t\t\tSDKROOT = macosx;
\t\t\t\tSWIFT_STRICT_CONCURRENCY = complete;
\t\t\t\tSWIFT_VERSION = 6.0;"""
add(f"\t\t{ids['proj_debug']} /* Debug */ = {{")
add("\t\t\tisa = XCBuildConfiguration;")
add("\t\t\tbuildSettings = {")
L.extend(common.split("\n"))
add("\t\t\t\tDEBUG_INFORMATION_FORMAT = dwarf;")
add("\t\t\t\tENABLE_TESTABILITY = YES;")
add("\t\t\t\tGCC_DYNAMIC_NO_PIC = NO;")
add("\t\t\t\tGCC_OPTIMIZATION_LEVEL = 0;")
add("\t\t\t\tGCC_PREPROCESSOR_DEFINITIONS = (")
add("\t\t\t\t\t\"DEBUG=1\",")
add("\t\t\t\t\t\"$(inherited)\",")
add("\t\t\t\t);")
add("\t\t\t\tMTL_ENABLE_DEBUG_INFO = INCLUDE_SOURCE;")
add("\t\t\t\tONLY_ACTIVE_ARCH = YES;")
add("\t\t\t\tSWIFT_ACTIVE_COMPILATION_CONDITIONS = \"DEBUG $(inherited)\";")
add("\t\t\t\tSWIFT_OPTIMIZATION_LEVEL = \"-Onone\";")
add("\t\t\t};")
add("\t\t\tname = Debug;")
add("\t\t};")
add(f"\t\t{ids['proj_release']} /* Release */ = {{")
add("\t\t\tisa = XCBuildConfiguration;")
add("\t\t\tbuildSettings = {")
L.extend(common.split("\n"))
add("\t\t\t\tDEBUG_INFORMATION_FORMAT = \"dwarf-with-dsym\";")
add("\t\t\t\tENABLE_NS_ASSERTIONS = NO;")
add("\t\t\t\tMTL_ENABLE_DEBUG_INFO = NO;")
add("\t\t\t\tONLY_ACTIVE_ARCH = NO;")
add("\t\t\t\tSWIFT_COMPILATION_MODE = wholemodule;")
add("\t\t\t};")
add("\t\t\tname = Release;")
add("\t\t};")
target = """\t\t\t\tASSETCATALOG_COMPILER_APPICON_NAME = AppIcon;
\t\t\t\tASSETCATALOG_COMPILER_GLOBAL_ACCENT_COLOR_NAME = AccentColor;
\t\t\t\tCODE_SIGN_ENTITLEMENTS = SolarMac/Solar.entitlements;
\t\t\t\tCODE_SIGN_IDENTITY = "-";
\t\t\t\tCODE_SIGN_STYLE = Manual;
\t\t\t\tCOMBINE_HIDPI_IMAGES = YES;
\t\t\t\tCURRENT_PROJECT_VERSION = 1;
\t\t\t\tDEVELOPMENT_TEAM = "";
\t\t\t\tENABLE_HARDENED_RUNTIME = NO;
\t\t\t\tGENERATE_INFOPLIST_FILE = NO;
\t\t\t\tINFOPLIST_FILE = SolarMac/Info.plist;
\t\t\t\tLD_RUNPATH_SEARCH_PATHS = (
\t\t\t\t\t"$(inherited)",
\t\t\t\t\t"@executable_path/../Frameworks",
\t\t\t\t);
\t\t\t\tMARKETING_VERSION = 6.0.0;
\t\t\t\tPRODUCT_BUNDLE_IDENTIFIER = com.ranfeld.solar.mac;
\t\t\t\tPRODUCT_NAME = "$(TARGET_NAME)";
\t\t\t\tSWIFT_EMIT_LOC_STRINGS = YES;
\t\t\t\tSWIFT_VERSION = 6.0;"""
for cfg_id, name in ((ids["target_debug"], "Debug"), (ids["target_release"], "Release")):
    add(f"\t\t{cfg_id} /* {name} */ = {{")
    add("\t\t\tisa = XCBuildConfiguration;")
    add("\t\t\tbuildSettings = {")
    L.extend(target.split("\n"))
    add("\t\t\t};")
    add(f"\t\t\tname = {name};")
    add("\t\t};")
add("/* End XCBuildConfiguration section */")
add("")
add("/* Begin XCConfigurationList section */")
add(f"\t\t{ids['proj_cfg_list']} /* Build configuration list for PBXProject \"SolarMac\" */ = {{")
add("\t\t\tisa = XCConfigurationList;")
add("\t\t\tbuildConfigurations = (")
add(f"\t\t\t\t{ids['proj_debug']} /* Debug */,")
add(f"\t\t\t\t{ids['proj_release']} /* Release */,")
add("\t\t\t);")
add("\t\t\tdefaultConfigurationIsVisible = 0;")
add("\t\t\tdefaultConfigurationName = Release;")
add("\t\t};")
add(f"\t\t{ids['target_cfg_list']} /* Build configuration list for PBXNativeTarget \"Solar\" */ = {{")
add("\t\t\tisa = XCConfigurationList;")
add("\t\t\tbuildConfigurations = (")
add(f"\t\t\t\t{ids['target_debug']} /* Debug */,")
add(f"\t\t\t\t{ids['target_release']} /* Release */,")
add("\t\t\t);")
add("\t\t\tdefaultConfigurationIsVisible = 0;")
add("\t\t\tdefaultConfigurationName = Release;")
add("\t\t};")
add("/* End XCConfigurationList section */")
add("\t};")
add(f"\trootObject = {ids['project']} /* Project object */;")
add("}")

os.makedirs("SolarMac.xcodeproj/xcshareddata/xcschemes", exist_ok=True)
with open("SolarMac.xcodeproj/project.pbxproj", "w", encoding="utf-8") as fh:
    fh.write("\n".join(L) + "\n")

scheme = f"""<?xml version="1.0" encoding="UTF-8"?>
<Scheme
   LastUpgradeVersion = "2600"
   version = "1.7">
   <BuildAction
      parallelizeBuildables = "YES"
      buildImplicitDependencies = "YES">
      <BuildActionEntries>
         <BuildActionEntry
            buildForTesting = "YES"
            buildForRunning = "YES"
            buildForProfiling = "YES"
            buildForArchiving = "YES"
            buildForAnalyzing = "YES">
            <BuildableReference
               BuildableIdentifier = "primary"
               BlueprintIdentifier = "{ids['target']}"
               BuildableName = "Solar.app"
               BlueprintName = "Solar"
               ReferencedContainer = "container:SolarMac.xcodeproj">
            </BuildableReference>
         </BuildActionEntry>
      </BuildActionEntries>
   </BuildAction>
   <TestAction
      buildConfiguration = "Debug"
      selectedDebuggerIdentifier = "Xcode.DebuggerFoundation.Debugger.LLDB"
      selectedLauncherIdentifier = "Xcode.DebuggerFoundation.Launcher.LLDB"
      shouldUseLaunchSchemeArgsEnv = "YES">
   </TestAction>
   <LaunchAction
      buildConfiguration = "Debug"
      selectedDebuggerIdentifier = "Xcode.DebuggerFoundation.Debugger.LLDB"
      selectedLauncherIdentifier = "Xcode.DebuggerFoundation.Launcher.LLDB"
      launchStyle = "0"
      useCustomWorkingDirectory = "NO"
      ignoresPersistentStateOnLaunch = "NO"
      debugDocumentVersioning = "YES"
      debugServiceExtension = "internal"
      allowLocationSimulation = "YES">
      <BuildableProductRunnable
         runnableDebuggingMode = "0">
         <BuildableReference
            BuildableIdentifier = "primary"
            BlueprintIdentifier = "{ids['target']}"
            BuildableName = "Solar.app"
            BlueprintName = "Solar"
            ReferencedContainer = "container:SolarMac.xcodeproj">
         </BuildableReference>
      </BuildableProductRunnable>
   </LaunchAction>
   <ProfileAction
      buildConfiguration = "Release"
      shouldUseLaunchSchemeArgsEnv = "YES"
      savedToolIdentifier = ""
      useCustomWorkingDirectory = "NO"
      debugDocumentVersioning = "YES">
      <BuildableProductRunnable
         runnableDebuggingMode = "0">
         <BuildableReference
            BuildableIdentifier = "primary"
            BlueprintIdentifier = "{ids['target']}"
            BuildableName = "Solar.app"
            BlueprintName = "Solar"
            ReferencedContainer = "container:SolarMac.xcodeproj">
         </BuildableReference>
      </BuildableProductRunnable>
   </ProfileAction>
   <AnalyzeAction
      buildConfiguration = "Debug">
   </AnalyzeAction>
   <ArchiveAction
      buildConfiguration = "Release"
      revealArchiveInOrganizer = "YES">
   </ArchiveAction>
</Scheme>
"""
with open("SolarMac.xcodeproj/xcshareddata/xcschemes/Solar.xcscheme", "w", encoding="utf-8") as fh:
    fh.write(scheme)
print(f"Wrote project.pbxproj ({len(L)} lines, {len(swift_files)} app sources, {len(test_files)} test file) and Solar.xcscheme")
