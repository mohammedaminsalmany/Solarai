#!/usr/bin/env python3
"""Generates SolarIOS.xcodeproj/project.pbxproj + Solar.xcscheme for Solar for iOS 1.0.0.

Targets:
  • Solar             — the iOS app (app.solar.ios): Sources/SolarCore + Sources/SolarApp,
                        SolarIOS/Assets.xcassets, SolarIOS/Info.plist, SolarIOS/Solar.entitlements
  • SolarWidgets      — the WidgetKit extension (app.solar.ios.widgets): Sources/SolarWidgets
  • SolarCoreTests    — unit test bundle (app.solar.ios.tests) hosting onto Solar.app

Run from the project root:  python3 tools/generate_pbxproj.py
"""
import hashlib
import os

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
os.chdir(ROOT)


def guid(key):
    return hashlib.md5(key.encode()).hexdigest()[:24].upper()


def q(s):
    return '"' + s.replace('\\', '\\\\').replace('"', '\\"') + '"'


core_files = ['Sources/SolarCore/' + f for f in sorted(os.listdir('Sources/SolarCore')) if f.endswith('.swift')]
app_files = ['Sources/SolarApp/' + f for f in sorted(os.listdir('Sources/SolarApp')) if f.endswith('.swift')]
widget_files = ['Sources/SolarWidgets/' + f for f in sorted(os.listdir('Sources/SolarWidgets')) if f.endswith('.swift')]
test_files = ['Tests/SolarCoreTests/' + f for f in sorted(os.listdir('Tests/SolarCoreTests')) if f.endswith('.swift')]

ids = {k: guid(k) for k in [
    'project', 'main_group', 'products_group', 'sources_group', 'core_group', 'app_group', 'widgets_sources_group',
    'tests_group', 'tests_inner_group', 'solarios_group',
    'assets_ref', 'assets_build', 'info_ref', 'ent_ref', 'widget_ent_ref', 'widget_info_ref',
    'target_app', 'target_widgets', 'target_tests',
    'product_app', 'product_widgets', 'product_tests',
    'app_sources_phase', 'app_frameworks_phase', 'app_resources_phase', 'app_embed_phase',
    'widgets_sources_phase', 'widgets_frameworks_phase', 'widgets_resources_phase',
    'tests_sources_phase', 'tests_frameworks_phase', 'tests_resources_phase',
    'proj_cfg_list', 'app_cfg_list', 'widgets_cfg_list', 'tests_cfg_list',
    'proj_debug', 'proj_release', 'app_debug', 'app_release', 'widgets_debug', 'widgets_release',
    'tests_debug', 'tests_release',
    'dep_app_widgets', 'proxy_app_widgets', 'dep_tests_app', 'proxy_tests_app',
    'embed_widgets_build',
]}

L = []
add = L.append
add('// !$*UTF8*$!')
add('{')
add('\tarchiveVersion = 1;')
add('\tclasses = {')
add('\t};')
add('\tobjectVersion = 56;')
add('\tobjects = {')
add('')

# ---------------- PBXBuildFile ----------------
add('/* Begin PBXBuildFile section */')
for path in core_files + app_files:
    bid = guid('build:' + path)
    fid = guid('file:' + path)
    add(f'\t\t{bid} /* {os.path.basename(path)} in Sources */ = {{isa = PBXBuildFile; fileRef = {fid} /* {os.path.basename(path)} */; }};')
for path in widget_files:
    bid = guid('build:' + path)
    fid = guid('file:' + path)
    add(f'\t\t{bid} /* {os.path.basename(path)} in Sources */ = {{isa = PBXBuildFile; fileRef = {fid} /* {os.path.basename(path)} */; }};')
for path in test_files:
    bid = guid('build:' + path)
    fid = guid('file:' + path)
    add(f'\t\t{bid} /* {os.path.basename(path)} in Sources */ = {{isa = PBXBuildFile; fileRef = {fid} /* {os.path.basename(path)} */; }};')
add(f"\t\t{ids['assets_build']} /* Assets.xcassets in Resources */ = {{isa = PBXBuildFile; fileRef = {ids['assets_ref']} /* Assets.xcassets */; }};")
add(f"\t\t{ids['embed_widgets_build']} /* SolarWidgets.appex in Embed Foundation Extensions */ = {{isa = PBXBuildFile; fileRef = {ids['product_widgets']} /* SolarWidgets.appex */; settings = {{ATTRIBUTES = (RemoveHeadersOnCopy, ); }}; }};")
add('/* End PBXBuildFile section */')
add('')

# ---------------- PBXContainerItemProxy ----------------
add('/* Begin PBXContainerItemProxy section */')
add(f"\t\t{ids['proxy_app_widgets']} /* PBXContainerItemProxy */ = {{")
add('\t\t\tisa = PBXContainerItemProxy;')
add(f"\t\t\tcontainerPortal = {ids['project']} /* Project object */;")
add('\t\t\tproxyType = 1;')
add(f"\t\t\tremoteGlobalIDString = {ids['target_widgets']};")
add('\t\t\tremoteInfo = SolarWidgets;')
add('\t\t};')
add(f"\t\t{ids['proxy_tests_app']} /* PBXContainerItemProxy */ = {{")
add('\t\t\tisa = PBXContainerItemProxy;')
add(f"\t\t\tcontainerPortal = {ids['project']} /* Project object */;")
add('\t\t\tproxyType = 1;')
add(f"\t\t\tremoteGlobalIDString = {ids['target_app']};")
add('\t\t\tremoteInfo = Solar;')
add('\t\t};')
add('/* End PBXContainerItemProxy section */')
add('')

# ---------------- PBXCopyFilesBuildPhase ----------------
add('/* Begin PBXCopyFilesBuildPhase section */')
add(f"\t\t{ids['app_embed_phase']} /* Embed Foundation Extensions */ = {{")
add('\t\t\tisa = PBXCopyFilesBuildPhase;')
add('\t\t\tbuildActionMask = 2147483647;')
add('\t\t\tdstPath = "";')
add('\t\t\tdstSubfolderSpec = 13;')
add('\t\t\tfiles = (')
add(f"\t\t\t\t{ids['embed_widgets_build']} /* SolarWidgets.appex in Embed Foundation Extensions */,")
add('\t\t\t);')
add('\t\t\tname = "Embed Foundation Extensions";')
add('\t\t\trunOnlyForDeploymentPostprocessing = 0;')
add('\t\t};')
add('/* End PBXCopyFilesBuildPhase section */')
add('')

# ---------------- PBXFileReference ----------------
add('/* Begin PBXFileReference section */')
add(f"\t\t{ids['product_app']} /* Solar.app */ = {{isa = PBXFileReference; explicitFileType = wrapper.application; includeInIndex = 0; path = Solar.app; sourceTree = BUILT_PRODUCTS_DIR; }};")
add(f"\t\t{ids['product_widgets']} /* SolarWidgets.appex */ = {{isa = PBXFileReference; explicitFileType = \"wrapper.app-extension\"; includeInIndex = 0; path = SolarWidgets.appex; sourceTree = BUILT_PRODUCTS_DIR; }};")
add(f"\t\t{ids['product_tests']} /* SolarCoreTests.xctest */ = {{isa = PBXFileReference; explicitFileType = wrapper.cfbundle; includeInIndex = 0; path = SolarCoreTests.xctest; sourceTree = BUILT_PRODUCTS_DIR; }};")
for path in core_files + app_files + widget_files + test_files:
    fid = guid('file:' + path)
    add(f"\t\t{fid} /* {os.path.basename(path)} */ = {{isa = PBXFileReference; lastKnownFileType = sourcecode.swift; path = {q(os.path.basename(path))}; sourceTree = \"<group>\"; }};")
add(f"\t\t{ids['assets_ref']} /* Assets.xcassets */ = {{isa = PBXFileReference; lastKnownFileType = folder.assetcatalog; path = Assets.xcassets; sourceTree = \"<group>\"; }};")
add(f"\t\t{ids['info_ref']} /* Info.plist */ = {{isa = PBXFileReference; lastKnownFileType = text.plist.xml; path = Info.plist; sourceTree = \"<group>\"; }};")
add(f"\t\t{ids['ent_ref']} /* Solar.entitlements */ = {{isa = PBXFileReference; lastKnownFileType = text.plist.entitlements; path = Solar.entitlements; sourceTree = \"<group>\"; }};")
add(f"\t\t{ids['widget_ent_ref']} /* SolarWidgets.entitlements */ = {{isa = PBXFileReference; lastKnownFileType = text.plist.entitlements; path = SolarWidgets.entitlements; sourceTree = \"<group>\"; }};")
add(f"\t\t{ids['widget_info_ref']} /* SolarWidgets-Info.plist */ = {{isa = PBXFileReference; lastKnownFileType = text.plist.xml; path = \"SolarWidgets-Info.plist\"; sourceTree = \"<group>\"; }};")
add('/* End PBXFileReference section */')
add('')

# ---------------- PBXFrameworksBuildPhase ----------------
add('/* Begin PBXFrameworksBuildPhase section */')
for key in ('app_frameworks_phase', 'widgets_frameworks_phase', 'tests_frameworks_phase'):
    add(f"\t\t{ids[key]} /* Frameworks */ = {{")
    add('\t\t\tisa = PBXFrameworksBuildPhase;')
    add('\t\t\tbuildActionMask = 2147483647;')
    add('\t\t\tfiles = (')
    add('\t\t\t);')
    add('\t\t\trunOnlyForDeploymentPostprocessing = 0;')
    add('\t\t};')
add('/* End PBXFrameworksBuildPhase section */')
add('')

# ---------------- PBXGroup ----------------
add('/* Begin PBXGroup section */')


def group(gid, name=None, path=None, children=()):
    add(f'\t\t{gid} = {{')
    add('\t\t\tisa = PBXGroup;')
    add('\t\t\tchildren = (')
    for c in children:
        add(f'\t\t\t\t{c},')
    add('\t\t\t);')
    if name is not None:
        add(f'\t\t\tname = {q(name)};')
    if path is not None:
        add(f'\t\t\tpath = {q(path)};')
    add('\t\t\tsourceTree = "<group>";')
    add('\t\t};')


def refs(paths, prefix):
    return [f"{guid('file:' + p)} /* {os.path.basename(p)} */" for p in paths if p.startswith(prefix)]


group(ids['main_group'], children=[
    f"{ids['sources_group']} /* Sources */", f"{ids['tests_group']} /* Tests */",
    f"{ids['solarios_group']} /* SolarIOS */", f"{ids['products_group']} /* Products */",
])
group(ids['products_group'], name='Products', children=[
    f"{ids['product_app']} /* Solar.app */", f"{ids['product_widgets']} /* SolarWidgets.appex */",
    f"{ids['product_tests']} /* SolarCoreTests.xctest */",
])
group(ids['sources_group'], path='Sources', children=[
    f"{ids['core_group']} /* SolarCore */", f"{ids['app_group']} /* SolarApp */", f"{ids['widgets_sources_group']} /* SolarWidgets */",
])
group(ids['core_group'], path='SolarCore', children=refs(core_files, 'Sources/SolarCore/'))
group(ids['app_group'], path='SolarApp', children=refs(app_files, 'Sources/SolarApp/'))
group(ids['widgets_sources_group'], path='SolarWidgets', children=refs(widget_files, 'Sources/SolarWidgets/'))
group(ids['tests_group'], name='Tests', path='Tests', children=[f"{ids['tests_inner_group']} /* SolarCoreTests */"])
group(ids['tests_inner_group'], path='SolarCoreTests', children=refs(test_files, 'Tests/SolarCoreTests/'))
group(ids['solarios_group'], path='SolarIOS', children=[
    f"{ids['assets_ref']} /* Assets.xcassets */", f"{ids['info_ref']} /* Info.plist */",
    f"{ids['ent_ref']} /* Solar.entitlements */", f"{ids['widget_ent_ref']} /* SolarWidgets.entitlements */",
    f"{ids['widget_info_ref']} /* SolarWidgets-Info.plist */",
])
add('/* End PBXGroup section */')
add('')

# ---------------- PBXNativeTarget ----------------
add('/* Begin PBXNativeTarget section */')


def target(tid, name, product_ref, product_name, ptype, phases, deps=()):
    add(f'\t\t{tid} /* {name} */ = {{')
    add('\t\t\tisa = PBXNativeTarget;')
    add(f'\t\t\tbuildConfigurationList = {ids["app_cfg_list" if tid == ids["target_app"] else ("widgets_cfg_list" if tid == ids["target_widgets"] else "tests_cfg_list")]} /* Build configuration list for PBXNativeTarget "{name}" */;')
    add('\t\t\tbuildPhases = (')
    for p in phases:
        add(f'\t\t\t\t{p},')
    add('\t\t\t);')
    add('\t\t\tbuildRules = (')
    add('\t\t\t);')
    add('\t\t\tdependencies = (')
    for d in deps:
        add(f'\t\t\t\t{d},')
    add('\t\t\t);')
    add(f'\t\t\tname = {name};')
    add(f'\t\t\tproductName = {name};')
    add(f'\t\t\tproductReference = {product_ref} /* {product_name} */;')
    add(f'\t\t\tproductType = {q(ptype)};')
    add('\t\t};')


target(ids['target_app'], 'Solar', ids['product_app'], 'Solar.app', 'com.apple.product-type.application', [
    f"{ids['app_sources_phase']} /* Sources */", f"{ids['app_frameworks_phase']} /* Frameworks */",
    f"{ids['app_resources_phase']} /* Resources */", f"{ids['app_embed_phase']} /* Embed Foundation Extensions */",
], deps=[f"{ids['dep_app_widgets']} /* PBXTargetDependency */"])
target(ids['target_widgets'], 'SolarWidgets', ids['product_widgets'], 'SolarWidgets.appex', 'com.apple.product-type.app-extension', [
    f"{ids['widgets_sources_phase']} /* Sources */", f"{ids['widgets_frameworks_phase']} /* Frameworks */",
    f"{ids['widgets_resources_phase']} /* Resources */",
])
target(ids['target_tests'], 'SolarCoreTests', ids['product_tests'], 'SolarCoreTests.xctest', 'com.apple.product-type.bundle.unit-test', [
    f"{ids['tests_sources_phase']} /* Sources */", f"{ids['tests_frameworks_phase']} /* Frameworks */",
    f"{ids['tests_resources_phase']} /* Resources */",
], deps=[f"{ids['dep_tests_app']} /* PBXTargetDependency */"])
add('/* End PBXNativeTarget section */')
add('')

# ---------------- PBXProject ----------------
add('/* Begin PBXProject section */')
add(f"\t\t{ids['project']} /* Project object */ = {{")
add('\t\t\tisa = PBXProject;')
add('\t\t\tattributes = {')
add('\t\t\t\tBuildIndependentTargetsInParallel = 1;')
add('\t\t\t\tLastSwiftUpdateCheck = 2600;')
add('\t\t\t\tLastUpgradeCheck = 2600;')
add('\t\t\t\tTargetAttributes = {')
add(f"\t\t\t\t\t{ids['target_app']} = {{")
add('\t\t\t\t\t\tCreatedOnToolsVersion = 26.0;')
add('\t\t\t\t\t};')
add(f"\t\t\t\t\t{ids['target_widgets']} = {{")
add('\t\t\t\t\t\tCreatedOnToolsVersion = 26.0;')
add('\t\t\t\t\t};')
add(f"\t\t\t\t\t{ids['target_tests']} = {{")
add('\t\t\t\t\t\tCreatedOnToolsVersion = 26.0;')
add(f"\t\t\t\t\t\tTestTargetID = {ids['target_app']};")
add('\t\t\t\t\t};')
add('\t\t\t\t};')
add('\t\t\t};')
add(f"\t\t\tbuildConfigurationList = {ids['proj_cfg_list']} /* Build configuration list for PBXProject \"SolarIOS\" */;")
add('\t\t\tcompatibilityVersion = "Xcode 15.0";')
add('\t\t\tdevelopmentRegion = en;')
add('\t\t\thasScannedForEncodings = 0;')
add('\t\t\tknownRegions = (')
add('\t\t\t\ten,')
add('\t\t\t\tBase,')
add('\t\t\t);')
add(f"\t\t\tmainGroup = {ids['main_group']};")
add(f"\t\t\tproductRefGroup = {ids['products_group']} /* Products */;")
add('\t\t\tprojectDirPath = "";')
add('\t\t\tprojectRoot = "";')
add('\t\t\ttargets = (')
add(f"\t\t\t\t{ids['target_app']} /* Solar */,")
add(f"\t\t\t\t{ids['target_widgets']} /* SolarWidgets */,")
add(f"\t\t\t\t{ids['target_tests']} /* SolarCoreTests */,")
add('\t\t\t);')
add('\t\t};')
add('/* End PBXProject section */')
add('')

# ---------------- PBXResourcesBuildPhase ----------------
add('/* Begin PBXResourcesBuildPhase section */')
add(f"\t\t{ids['app_resources_phase']} /* Resources */ = {{")
add('\t\t\tisa = PBXResourcesBuildPhase;')
add('\t\t\tbuildActionMask = 2147483647;')
add('\t\t\tfiles = (')
add(f"\t\t\t\t{ids['assets_build']} /* Assets.xcassets in Resources */,")
add('\t\t\t);')
add('\t\t\trunOnlyForDeploymentPostprocessing = 0;')
add('\t\t};')
for key in ('widgets_resources_phase', 'tests_resources_phase'):
    add(f"\t\t{ids[key]} /* Resources */ = {{")
    add('\t\t\tisa = PBXResourcesBuildPhase;')
    add('\t\t\tbuildActionMask = 2147483647;')
    add('\t\t\tfiles = (')
    add('\t\t\t);')
    add('\t\t\trunOnlyForDeploymentPostprocessing = 0;')
    add('\t\t};')
add('/* End PBXResourcesBuildPhase section */')
add('')

# ---------------- PBXSourcesBuildPhase ----------------
add('/* Begin PBXSourcesBuildPhase section */')
add(f"\t\t{ids['app_sources_phase']} /* Sources */ = {{")
add('\t\t\tisa = PBXSourcesBuildPhase;')
add('\t\t\tbuildActionMask = 2147483647;')
add('\t\t\tfiles = (')
for path in core_files + app_files:
    bid = guid('build:' + path)
    add(f"\t\t\t\t{bid} /* {os.path.basename(path)} in Sources */,")
add('\t\t\t);')
add('\t\t\trunOnlyForDeploymentPostprocessing = 0;')
add('\t\t};')
add(f"\t\t{ids['widgets_sources_phase']} /* Sources */ = {{")
add('\t\t\tisa = PBXSourcesBuildPhase;')
add('\t\t\tbuildActionMask = 2147483647;')
add('\t\t\tfiles = (')
for path in widget_files:
    bid = guid('build:' + path)
    add(f"\t\t\t\t{bid} /* {os.path.basename(path)} in Sources */,")
add('\t\t\t);')
add('\t\t\trunOnlyForDeploymentPostprocessing = 0;')
add('\t\t};')
add(f"\t\t{ids['tests_sources_phase']} /* Sources */ = {{")
add('\t\t\tisa = PBXSourcesBuildPhase;')
add('\t\t\tbuildActionMask = 2147483647;')
add('\t\t\tfiles = (')
for path in test_files:
    bid = guid('build:' + path)
    add(f"\t\t\t\t{bid} /* {os.path.basename(path)} in Sources */,")
add('\t\t\t);')
add('\t\t\trunOnlyForDeploymentPostprocessing = 0;')
add('\t\t};')
add('/* End PBXSourcesBuildPhase section */')
add('')

# ---------------- PBXTargetDependency ----------------
add('/* Begin PBXTargetDependency section */')
add(f"\t\t{ids['dep_app_widgets']} /* PBXTargetDependency */ = {{")
add('\t\t\tisa = PBXTargetDependency;')
add(f"\t\t\ttarget = {ids['target_widgets']} /* SolarWidgets */;")
add(f"\t\t\ttargetProxy = {ids['proxy_app_widgets']} /* PBXContainerItemProxy */;")
add('\t\t};')
add(f"\t\t{ids['dep_tests_app']} /* PBXTargetDependency */ = {{")
add('\t\t\tisa = PBXTargetDependency;')
add(f"\t\t\ttarget = {ids['target_app']} /* Solar */;")
add(f"\t\t\ttargetProxy = {ids['proxy_tests_app']} /* PBXContainerItemProxy */;")
add('\t\t};')
add('/* End PBXTargetDependency section */')
add('')

# ---------------- XCBuildConfiguration ----------------
add('/* Begin XCBuildConfiguration section */')

project_common = [
    'ALWAYS_SEARCH_USER_PATHS = NO;',
    'CLANG_ANALYZER_NONNULL = YES;',
    'CLANG_CXX_LANGUAGE_STANDARD = "gnu++20";',
    'CLANG_ENABLE_MODULES = YES;',
    'CLANG_ENABLE_OBJC_ARC = YES;',
    'CLANG_ENABLE_OBJC_WEAK = YES;',
    'CLANG_WARN_BOOL_CONVERSION = YES;',
    'CLANG_WARN_CONSTANT_CONVERSION = YES;',
    'CLANG_WARN_DOCUMENTATION_COMMENTS = YES;',
    'CLANG_WARN_EMPTY_BODY = YES;',
    'CLANG_WARN_ENUM_CONVERSION = YES;',
    'CLANG_WARN_INT_CONVERSION = YES;',
    'CLANG_WARN_UNREACHABLE_CODE = YES;',
    'COPY_PHASE_STRIP = NO;',
    'ENABLE_STRICT_OBJC_MSGSEND = YES;',
    'GCC_C_LANGUAGE_STANDARD = gnu17;',
    'GCC_NO_COMMON_BLOCKS = YES;',
    'GCC_WARN_64_TO_32_BIT_CONVERSION = YES;',
    'GCC_WARN_ABOUT_RETURN_TYPE = YES_ERROR;',
    'GCC_WARN_UNDECLARED_SELECTOR = YES;',
    'GCC_WARN_UNINITIALIZED_AUTOS = YES_AGGRESSIVE;',
    'GCC_WARN_UNUSED_FUNCTION = YES;',
    'GCC_WARN_UNUSED_VARIABLE = YES;',
    'IPHONEOS_DEPLOYMENT_TARGET = 17.0;',
    'LOCALIZATION_PREFERS_STRING_CATALOGS = YES;',
    'MTL_FAST_MATH = YES;',
    'SDKROOT = iphoneos;',
    'SWIFT_STRICT_CONCURRENCY = complete;',
    'SWIFT_VERSION = 6.0;',
]


def config(cid, name, settings):
    add(f'\t\t{cid} /* {name} */ = {{')
    add('\t\t\tisa = XCBuildConfiguration;')
    add('\t\t\tbuildSettings = {')
    for s in settings:
        add('\t\t\t\t' + s)
    add('\t\t\t};')
    add(f'\t\t\tname = {name};')
    add('\t\t};')


config(ids['proj_debug'], 'Debug', project_common + [
    'DEBUG_INFORMATION_FORMAT = dwarf;', 'ENABLE_TESTABILITY = YES;', 'GCC_DYNAMIC_NO_PIC = NO;',
    'GCC_OPTIMIZATION_LEVEL = 0;', 'GCC_PREPROCESSOR_DEFINITIONS = (', '\t"DEBUG=1",', '\t"$(inherited)",', ');',
    'MTL_ENABLE_DEBUG_INFO = INCLUDE_SOURCE;', 'ONLY_ACTIVE_ARCH = YES;',
    'SWIFT_ACTIVE_COMPILATION_CONDITIONS = "DEBUG $(inherited)";', 'SWIFT_OPTIMIZATION_LEVEL = "-Onone";',
])
config(ids['proj_release'], 'Release', project_common + [
    'DEBUG_INFORMATION_FORMAT = "dwarf-with-dsym";', 'ENABLE_NS_ASSERTIONS = NO;', 'MTL_ENABLE_DEBUG_INFO = NO;',
    'ONLY_ACTIVE_ARCH = NO;', 'SWIFT_COMPILATION_MODE = wholemodule;', 'VALIDATE_PRODUCT = YES;',
])

app_settings = [
    'ASSETCATALOG_COMPILER_APPICON_NAME = AppIcon;',
    'ASSETCATALOG_COMPILER_GLOBAL_ACCENT_COLOR_NAME = AccentColor;',
    'CODE_SIGN_ENTITLEMENTS = SolarIOS/Solar.entitlements;',
    'CODE_SIGN_STYLE = Automatic;',
    'CURRENT_PROJECT_VERSION = 1;',
    'DEVELOPMENT_TEAM = "";',
    'ENABLE_PREVIEWS = YES;',
    'GENERATE_INFOPLIST_FILE = NO;',
    'INFOPLIST_FILE = SolarIOS/Info.plist;',
    'LD_RUNPATH_SEARCH_PATHS = (',
    '\t"$(inherited)",',
    '\t"@executable_path/Frameworks",',
    ');',
    'MARKETING_VERSION = 1.0.0;',
    'PRODUCT_BUNDLE_IDENTIFIER = app.solar.ios;',
    'PRODUCT_NAME = "$(TARGET_NAME)";',
    'SUPPORTED_PLATFORMS = "iphoneos iphonesimulator";',
    'SUPPORTS_MACCATALYST = NO;',
    'SWIFT_EMIT_LOC_STRINGS = YES;',
    'TARGETED_DEVICE_FAMILY = "1,2";',
]
widget_settings = [
    'APPLICATION_EXTENSION_API_ONLY = YES;',
    'CODE_SIGN_ENTITLEMENTS = SolarIOS/SolarWidgets.entitlements;',
    'CODE_SIGN_STYLE = Automatic;',
    'CURRENT_PROJECT_VERSION = 1;',
    'DEVELOPMENT_TEAM = "";',
    'GENERATE_INFOPLIST_FILE = NO;',
    'INFOPLIST_FILE = SolarIOS/SolarWidgets-Info.plist;',
    'LD_RUNPATH_SEARCH_PATHS = (',
    '\t"$(inherited)",',
    '\t"@executable_path/Frameworks",',
    '\t"@executable_path/../../Frameworks",',
    ');',
    'MARKETING_VERSION = 1.0.0;',
    'PRODUCT_BUNDLE_IDENTIFIER = app.solar.ios.widgets;',
    'PRODUCT_NAME = "$(TARGET_NAME)";',
    'SKIP_INSTALL = YES;',
    'SUPPORTED_PLATFORMS = "iphoneos iphonesimulator";',
    'SUPPORTS_MACCATALYST = NO;',
    'SWIFT_EMIT_LOC_STRINGS = YES;',
    'TARGETED_DEVICE_FAMILY = "1,2";',
]
tests_settings = [
    'BUNDLE_LOADER = "$(TEST_HOST)";',
    'CODE_SIGN_STYLE = Automatic;',
    'CURRENT_PROJECT_VERSION = 1;',
    'DEVELOPMENT_TEAM = "";',
    'GENERATE_INFOPLIST_FILE = YES;',
    'MARKETING_VERSION = 1.0.0;',
    'PRODUCT_BUNDLE_IDENTIFIER = app.solar.ios.tests;',
    'PRODUCT_NAME = "$(TARGET_NAME)";',
    'SUPPORTED_PLATFORMS = "iphoneos iphonesimulator";',
    'SUPPORTS_MACCATALYST = NO;',
    'SWIFT_EMIT_LOC_STRINGS = NO;',
    'TARGETED_DEVICE_FAMILY = "1,2";',
    'TEST_HOST = "$(BUILT_PRODUCTS_DIR)/Solar.app/$(BUNDLE_EXECUTABLE_FOLDER_PATH)/Solar";',
]
for cid, name in ((ids['app_debug'], 'Debug'), (ids['app_release'], 'Release')):
    config(cid, name, app_settings)
for cid, name in ((ids['widgets_debug'], 'Debug'), (ids['widgets_release'], 'Release')):
    config(cid, name, widget_settings)
for cid, name in ((ids['tests_debug'], 'Debug'), (ids['tests_release'], 'Release')):
    config(cid, name, tests_settings)
add('/* End XCBuildConfiguration section */')
add('')

# ---------------- XCConfigurationList ----------------
add('/* Begin XCConfigurationList section */')


def cfg_list(cid, label, debug, release):
    add(f'\t\t{cid} /* {label} */ = {{')
    add('\t\t\tisa = XCConfigurationList;')
    add('\t\t\tbuildConfigurations = (')
    add(f'\t\t\t\t{debug} /* Debug */,')
    add(f'\t\t\t\t{release} /* Release */,')
    add('\t\t\t);')
    add('\t\t\tdefaultConfigurationIsVisible = 0;')
    add('\t\t\tdefaultConfigurationName = Release;')
    add('\t\t};')


cfg_list(ids['proj_cfg_list'], 'Build configuration list for PBXProject "SolarIOS"', ids['proj_debug'], ids['proj_release'])
cfg_list(ids['app_cfg_list'], 'Build configuration list for PBXNativeTarget "Solar"', ids['app_debug'], ids['app_release'])
cfg_list(ids['widgets_cfg_list'], 'Build configuration list for PBXNativeTarget "SolarWidgets"', ids['widgets_debug'], ids['widgets_release'])
cfg_list(ids['tests_cfg_list'], 'Build configuration list for PBXNativeTarget "SolarCoreTests"', ids['tests_debug'], ids['tests_release'])
add('/* End XCConfigurationList section */')
add('\t};')
add(f'\trootObject = {ids["project"]} /* Project object */;')
add('}')

scheme_dir = 'SolarIOS.xcodeproj/xcshareddata/xcschemes'
os.makedirs(scheme_dir, exist_ok=True)
with open('SolarIOS.xcodeproj/project.pbxproj', 'w', encoding='utf-8') as fh:
    fh.write('\n'.join(L) + '\n')


def buildable_ref(bid, name, blueprint):
    return (f'<BuildableReference\n'
            f'               BuildableIdentifier = "primary"\n'
            f'               BlueprintIdentifier = "{bid}"\n'
            f'               BuildableName = "{name}"\n'
            f'               BlueprintName = "{blueprint}"\n'
            f'               ReferencedContainer = "container:SolarIOS.xcodeproj">\n'
            f'            </BuildableReference>')


scheme = f'''<?xml version="1.0" encoding="UTF-8"?>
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
            {buildable_ref(ids['target_app'], 'Solar.app', 'Solar')}
         </BuildActionEntry>
      </BuildActionEntries>
   </BuildAction>
   <TestAction
      buildConfiguration = "Debug"
      selectedDebuggerIdentifier = "Xcode.DebuggerFoundation.Debugger.LLDB"
      selectedLauncherIdentifier = "Xcode.DebuggerFoundation.Launcher.LLDB"
      shouldUseLaunchSchemeArgsEnv = "YES">
      <Testables>
         <TestableReference
            skipped = "NO">
            {buildable_ref(ids['target_tests'], 'SolarCoreTests.xctest', 'SolarCoreTests')}
         </TestableReference>
      </Testables>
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
         {buildable_ref(ids['target_app'], 'Solar.app', 'Solar')}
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
         {buildable_ref(ids['target_app'], 'Solar.app', 'Solar')}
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
'''
with open(os.path.join(scheme_dir, 'Solar.xcscheme'), 'w', encoding='utf-8') as fh:
    fh.write(scheme)
print(f'Wrote project.pbxproj ({len(L)} lines): {len(core_files)} core + {len(app_files)} app + {len(widget_files)} widget + {len(test_files)} test Swift files')
