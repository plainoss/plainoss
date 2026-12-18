import * as fs from "node:fs";
import * as path from "node:path";

interface MobileTool {
  rootDir: string;
  toolKebab: string;
  toolPascal: string;
  toolTitle: string;
  toolClean: string;
}

const wrapperFiles = [
  "gradlew",
  "gradlew.bat",
  "gradle/wrapper/gradle-wrapper.jar",
  "gradle/wrapper/gradle-wrapper.properties",
];

const sharedReferenceFiles = [
  "mobile-build-logic/settings.gradle.kts",
  "mobile-build-logic/build.gradle.kts",
  "mobile-build-logic/gradle/libs.versions.toml",
  "packages/kmp-foundation/build.gradle.kts",
  "packages/kmp-foundation/compose/build.gradle.kts",
  "packages/ios-foundation/Package.swift",
];

export function validateMobileTemplate(rootDir: string): void {
  for (const relativeFile of wrapperFiles) {
    const source = path.join(rootDir, "apps/ar-ruler-mobile", relativeFile);
    if (!fs.existsSync(source)) {
      throw new Error(`Missing Gradle wrapper reference: ${source}`);
    }
  }
  for (const relativeFile of sharedReferenceFiles) {
    const source = path.join(rootDir, relativeFile);
    if (!fs.existsSync(source)) {
      throw new Error(`Missing native scaffold reference: ${source}`);
    }
  }
}

export function scaffoldMobile(tool: MobileTool): void {
  const { rootDir, toolKebab, toolPascal, toolTitle, toolClean } = tool;
  const mobileDir = path.join(rootDir, "apps", `${toolKebab}-mobile`);
  const packageName = `app.plainoss.${toolClean}`;
  const packagePath = packageName.replaceAll(".", "/");
  const wrapperSourceDir = path.join(rootDir, "apps/ar-ruler-mobile");

  function write(relativeFile: string, content: string): void {
    const destination = path.join(mobileDir, relativeFile);
    fs.mkdirSync(path.dirname(destination), { recursive: true });
    fs.writeFileSync(destination, content);
  }

  for (const relativeFile of wrapperFiles) {
    const source = path.join(wrapperSourceDir, relativeFile);
    const destination = path.join(mobileDir, relativeFile);
    fs.mkdirSync(path.dirname(destination), { recursive: true });
    fs.copyFileSync(source, destination);
  }
  fs.chmodSync(path.join(mobileDir, "gradlew"), 0o755);

  write(
    "settings.gradle.kts",
    `pluginManagement {
    includeBuild("../../mobile-build-logic")
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
    versionCatalogs {
        create("libs") {
            from(files("../../mobile-build-logic/gradle/libs.versions.toml"))
        }
    }
}

rootProject.name = "${toolKebab}-mobile"

include(":shared", ":androidApp", ":kmp-foundation", ":kmp-foundation-compose")
project(":kmp-foundation").projectDir = file("../../packages/kmp-foundation")
project(":kmp-foundation-compose").projectDir = file("../../packages/kmp-foundation/compose")
`,
  );

  write(
    "build.gradle.kts",
    `// Convention plugins and versions live in ../../mobile-build-logic.\n`,
  );

  write(
    "gradle.properties",
    `org.gradle.jvmargs=-Xmx4g -Dfile.encoding=UTF-8
org.gradle.configuration-cache=true
org.gradle.caching=true
org.gradle.parallel=true
android.useAndroidX=true
kotlin.code.style=official
`,
  );

  write(
    "shared/build.gradle.kts",
    `plugins {
    id("plainoss.kmp.apple.framework")
}

kotlin {
    android {
        namespace = "${packageName}.shared"
    }

    sourceSets {
        commonTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
`,
  );

  write(
    `shared/src/commonMain/kotlin/${packagePath}/core/${toolPascal}.kt`,
    `package ${packageName}.core

/** Portable calculation logic shared by Android and iOS. */
fun compute${toolPascal}(input: Double): Double = input
`,
  );

  write(
    `shared/src/commonMain/kotlin/${packagePath}/mvi/${toolPascal}Store.kt`,
    `package ${packageName}.mvi

import app.plainoss.foundation.mvi.BaseStore
import app.plainoss.foundation.mvi.NoEffect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import ${packageName}.core.compute${toolPascal}

data class ${toolPascal}State(
    val inputText: String = "10",
    val result: Double? = compute${toolPascal}(10.0),
)

sealed interface ${toolPascal}Action {
    data class SetInput(val text: String) : ${toolPascal}Action
}

class ${toolPascal}Store(
    scope: CoroutineScope,
) : BaseStore<${toolPascal}State, ${toolPascal}Action, NoEffect>(${toolPascal}State(), scope) {
    constructor() : this(CoroutineScope(SupervisorJob() + Dispatchers.Default))
    override fun handle(action: ${toolPascal}Action) {
        when (action) {
            is ${toolPascal}Action.SetInput -> {
                val parsed = action.text.toDoubleOrNull()?.takeIf { it.isFinite() }
                updateState {
                    it.copy(
                        inputText = action.text,
                        result = parsed?.let(::compute${toolPascal}),
                    )
                }
            }
        }
    }
}
`,
  );

  write(
    `shared/src/commonTest/kotlin/${packagePath}/core/${toolPascal}Test.kt`,
    `package ${packageName}.core

import app.plainoss.foundation.mvi.NoEffect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.runTest
import ${packageName}.mvi.${toolPascal}Action
import ${packageName}.mvi.${toolPascal}Store
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ${toolPascal}Test {
    @Test
    fun computesCorrectly() {
        assertEquals(42.0, compute${toolPascal}(42.0))
    }

    @Test
    fun storeUpdatesComputedResult() = runTest {
        val store = ${toolPascal}Store(CoroutineScope(coroutineContext + SupervisorJob()))
        store.dispatch(${toolPascal}Action.SetInput("25"))
        assertEquals(25.0, store.state.value.result)

        store.dispatch(${toolPascal}Action.SetInput("abc"))
        assertNull(store.state.value.result)
        assertEquals(NoEffect, NoEffect)
        store.close()
    }
}
`,
  );

  // Canonical i18n source + synchronized initial en outputs.
  const enI18n = {
    locale: "en",
    entries: {
      app_name: {
        kind: "string",
        common: toolTitle,
        translatable: false,
      },
      tagline: {
        kind: "string",
        common: "Free, ad-free utility by PlainOSS",
      },
      input_label: {
        kind: "string",
        common: "Input value",
      },
      input_hint: {
        kind: "string",
        common: "Calculated on your device",
      },
      input_error: {
        kind: "string",
        common: "Enter a valid number",
      },
      result_value: {
        kind: "string",
        common: "Result: %1$s",
      },
      result_empty: {
        kind: "string",
        common: "Result: —",
      },
    },
  };
  write("i18n/en.json", `${JSON.stringify(enI18n, null, 2)}\n`);

  write(
    "androidApp/src/main/res/resources.properties",
    "unqualifiedResLocale=en-US\n",
  );

  write(
    "androidApp/src/main/res/values/strings.xml",
    `<?xml version="1.0" encoding="utf-8"?>
<!-- Generated by tools/i18n/generate_strings.py; do not edit directly. -->
<resources>
    <string name="app_name" translatable="false">${toolTitle}</string>
    <string name="tagline">Free, ad-free utility by PlainOSS</string>
    <string name="input_label">Input value</string>
    <string name="input_hint">Calculated on your device</string>
    <string name="input_error">Enter a valid number</string>
    <string name="result_value">Result: %1$s</string>
    <string name="result_empty">Result: —</string>
</resources>
`,
  );

  const xcstrings = {
    sourceLanguage: "en",
    strings: {
      app_name: {
        shouldTranslate: false,
        localizations: {
          en: { stringUnit: { state: "translated", value: toolTitle } },
        },
      },
      tagline: {
        localizations: {
          en: {
            stringUnit: {
              state: "translated",
              value: "Free, ad-free utility by PlainOSS",
            },
          },
        },
      },
      input_label: {
        localizations: {
          en: { stringUnit: { state: "translated", value: "Input value" } },
        },
      },
      input_hint: {
        localizations: {
          en: {
            stringUnit: {
              state: "translated",
              value: "Calculated on your device",
            },
          },
        },
      },
      input_error: {
        localizations: {
          en: {
            stringUnit: { state: "translated", value: "Enter a valid number" },
          },
        },
      },
      result_value: {
        localizations: {
          en: { stringUnit: { state: "translated", value: "Result: %1$@" } },
        },
      },
      result_empty: {
        localizations: {
          en: { stringUnit: { state: "translated", value: "Result: —" } },
        },
      },
    },
    version: "1.0",
  };
  write(
    `iosApp/${toolPascal}/Localizable.xcstrings`,
    `${JSON.stringify(xcstrings, null, 2)}\n`,
  );

  write(
    "androidApp/build.gradle.kts",
    `plugins {
    id("plainoss.android.app")
    id("plainoss.android.roborazzi")
}

android {
    namespace = "${packageName}"

    defaultConfig {
        applicationId = "${packageName}"
        targetSdk = 36
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(project(":kmp-foundation-compose"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
`,
  );

  write(
    "androidApp/proguard-rules.pro",
    `# Keep rules for ${toolTitle} release builds.\n`,
  );

  write(
    "androidApp/src/main/res/xml/data_extraction_rules.xml",
    `<?xml version="1.0" encoding="utf-8"?>
<data-extraction-rules>
    <cloud-backup>
        <exclude domain="root" path="." />
        <exclude domain="file" path="." />
        <exclude domain="database" path="." />
        <exclude domain="sharedpref" path="." />
        <exclude domain="external" path="." />
    </cloud-backup>
    <device-transfer>
        <exclude domain="root" path="." />
        <exclude domain="file" path="." />
        <exclude domain="database" path="." />
        <exclude domain="sharedpref" path="." />
        <exclude domain="external" path="." />
    </device-transfer>
</data-extraction-rules>
`,
  );

  write(
    "androidApp/src/main/AndroidManifest.xml",
    `<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <application
        android:allowBackup="false"
        android:dataExtractionRules="@xml/data_extraction_rules"
        android:fullBackupContent="false"
        android:icon="@drawable/ic_tool"
        android:label="@string/app_name"
        android:supportsRtl="true"
        android:theme="@style/Theme.PlainTool">
        <activity android:name=".MainActivity" android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
    </application>
</manifest>
`,
  );

  write(
    "androidApp/src/main/res/values/styles.xml",
    `<?xml version="1.0" encoding="utf-8"?>
<resources>
    <style name="Theme.PlainTool" parent="android:style/Theme.Material.Light.NoActionBar">
        <item name="android:windowLightStatusBar">true</item>
        <item name="android:windowActionModeOverlay">true</item>
        <item name="android:fontFamily">sans</item>
    </style>
</resources>
`,
  );

  write(
    "androidApp/src/main/res/drawable/ic_tool.xml",
    `<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="48dp" android:height="48dp"
    android:viewportWidth="48" android:viewportHeight="48">
    <path android:fillColor="#2563EB" android:pathData="M0,0h48v48h-48z" />
    <path android:fillColor="#FFFFFF" android:pathData="M12,12h24v6h-18v18h-6z" />
</vector>
`,
  );

  write(
    `androidApp/src/main/kotlin/${packagePath}/MainActivity.kt`,
    `package ${packageName}

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ${packageName}.mvi.${toolPascal}Action
import ${packageName}.mvi.${toolPascal}State
import ${packageName}.mvi.${toolPascal}Store

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val store = remember { ${toolPascal}Store() }
            val state by store.state.collectAsStateWithLifecycle()
            ${toolPascal}Screen(
                state = state,
                onInputChanged = { store.dispatch(${toolPascal}Action.SetInput(it)) },
            )
        }
    }
}

@Composable
fun ${toolPascal}Screen(
    state: ${toolPascal}State,
    onInputChanged: (String) -> Unit,
    darkTheme: Boolean = isSystemInDarkTheme(),
) {
    val context = LocalContext.current
    val colors = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        if (darkTheme) darkColorScheme() else lightColorScheme()
    }
    MaterialTheme(colorScheme = colors) {
        Scaffold { insets ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(insets)
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(
                    modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineLarge,
                    )
                    Text(
                        text = stringResource(R.string.tagline),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = state.inputText,
                        onValueChange = onInputChanged,
                        label = { Text(stringResource(R.string.input_label)) },
                        supportingText = {
                            Text(
                                stringResource(
                                    if (state.result == null) R.string.input_error else R.string.input_hint,
                                ),
                            )
                        },
                        isError = state.result == null,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = state.result?.let {
                            stringResource(R.string.result_value, it.toString())
                        } ?: stringResource(R.string.result_empty),
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
            }
        }
    }
}
`,
  );

  write(
    "androidApp/src/test/resources/robolectric.properties",
    `sdk=35
graphicsMode=NATIVE
`,
  );

  write(
    `androidApp/src/test/kotlin/${packagePath}/SnapshotTest.kt`,
    `package ${packageName}

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import ${packageName}.mvi.${toolPascal}State

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SnapshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun capturesMainScreenLight() {
        composeRule.setContent {
            ${toolPascal}Screen(
                state = ${toolPascal}State(),
                onInputChanged = {},
                darkTheme = false,
            )
        }
        composeRule.onRoot().captureRoboImage()
    }
}
`,
  );

  // iOS App (SwiftUI + PlainOssUI + SKIE static framework + XcodeGen + AppIcon.icon)
  write(
    "iosApp/ExportOptions.plist",
    `<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
	<key>method</key>
	<string>app-store-connect</string>
	<key>signingStyle</key>
	<string>automatic</string>
	<key>uploadSymbols</key>
	<true/>
</dict>
</plist>
`,
  );

  write(
    "iosApp/project.yml",
    `name: ${toolPascal}
options:
  bundleIdPrefix: app.plainoss
  deploymentTarget:
    iOS: "17.0"
  createIntermediateGroups: true
  developmentLanguage: en
  fileTypes:
    icon:
      file: true
packages:
  PlainOssUI:
    path: ../../../packages/ios-foundation
settings:
  base:
    MARKETING_VERSION: "0.1.0"
    CURRENT_PROJECT_VERSION: "1"
    SWIFT_VERSION: "5.0"
    DEVELOPMENT_TEAM: ""
    CODE_SIGN_STYLE: Automatic
    TARGETED_DEVICE_FAMILY: "1,2"
    ENABLE_USER_SCRIPT_SANDBOXING: NO
    DEAD_CODE_STRIPPING: YES
targets:
  ${toolPascal}:
    type: application
    platform: iOS
    sources:
      - path: ${toolPascal}
        excludes:
          - "**/*.md"
    dependencies:
      - package: PlainOssUI
        product: PlainOssUI
    preBuildScripts:
      - name: Build ${toolPascal}Kit
        basedOnDependencyAnalysis: false
        shell: /bin/bash
        script: |
          if [ "YES" = "$OVERRIDE_KOTLIN_BUILD_IDE_SUPPORTED" ]; then
            echo "Skipping Gradle build task invocation due to OVERRIDE_KOTLIN_BUILD_IDE_SUPPORTED=YES"
            exit 0
          fi
          if [ -z "$JAVA_HOME" ]; then
            for candidate in \
              "/Applications/Android Studio.app/Contents/jbr/Contents/Home" \
              /opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home \
              /opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home \
              /opt/homebrew/opt/openjdk/libexec/openjdk.jdk/Contents/Home; do
              if [ -x "$candidate/bin/java" ]; then export JAVA_HOME="$candidate"; break; fi
            done
          fi
          cd "$SRCROOT/.."
          ./gradlew :shared:embedAndSignAppleFrameworkForXcode
    settings:
      base:
        PRODUCT_NAME: ${toolPascal}
        PRODUCT_BUNDLE_IDENTIFIER: ${packageName}
        INFOPLIST_FILE: ${toolPascal}/Info.plist
        GENERATE_INFOPLIST_FILE: NO
        ASSETCATALOG_COMPILER_APPICON_NAME: AppIcon
        FRAMEWORK_SEARCH_PATHS:
          - "$(inherited)"
          - "$(SRCROOT)/../shared/build/xcode-frameworks/$(CONFIGURATION)/$(SDK_NAME)"
        OTHER_LDFLAGS:
          - "$(inherited)"
          - "-framework"
          - "${toolPascal}Kit"
          - "-lc++"
        SUPPORTS_MACCATALYST: NO
        SUPPORTS_MAC_DESIGNED_FOR_IPHONE_IPAD: NO
  ${toolPascal}Tests:
    type: bundle.unit-test
    platform: iOS
    sources:
      - path: ${toolPascal}Tests
    dependencies:
      - target: ${toolPascal}
      - package: PlainOssUI
        product: PlainOssSnapshotTesting
    settings:
      base:
        PRODUCT_BUNDLE_IDENTIFIER: ${packageName}.tests
        GENERATE_INFOPLIST_FILE: YES
        TEST_HOST: "$(BUILT_PRODUCTS_DIR)/${toolPascal}.app/${toolPascal}"
        BUNDLE_LOADER: "$(TEST_HOST)"
        FRAMEWORK_SEARCH_PATHS:
          - "$(inherited)"
          - "$(SRCROOT)/../shared/build/xcode-frameworks/$(CONFIGURATION)/$(SDK_NAME)"
schemes:
  ${toolPascal}:
    build:
      targets:
        ${toolPascal}: all
        ${toolPascal}Tests: [test]
    run:
      config: Debug
    test:
      config: Debug
      targets:
        - ${toolPascal}Tests
    archive:
      config: Release
`,
  );

  write(
    `iosApp/${toolPascal}/Info.plist`,
    `<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
	<key>CFBundleDevelopmentRegion</key>
	<string>en</string>
	<key>CFBundleDisplayName</key>
	<string>${toolTitle}</string>
	<key>CFBundleExecutable</key>
	<string>$(EXECUTABLE_NAME)</string>
	<key>CFBundleIdentifier</key>
	<string>$(PRODUCT_BUNDLE_IDENTIFIER)</string>
	<key>CFBundleInfoDictionaryVersion</key>
	<string>6.0</string>
	<key>CFBundleName</key>
	<string>$(PRODUCT_NAME)</string>
	<key>CFBundlePackageType</key>
	<string>$(PRODUCT_BUNDLE_PACKAGE_TYPE)</string>
	<key>CFBundleShortVersionString</key>
	<string>$(MARKETING_VERSION)</string>
	<key>CFBundleVersion</key>
	<string>$(CURRENT_PROJECT_VERSION)</string>
	<key>CFBundleLocalizations</key>
	<array>
		<string>en</string>
	</array>
	<key>LSRequiresIPhoneOS</key>
	<true/>
	<key>ITSAppUsesNonExemptEncryption</key>
	<false/>
	<key>UILaunchScreen</key>
	<dict/>
	<key>UISupportedInterfaceOrientations</key>
	<array>
		<string>UIInterfaceOrientationPortrait</string>
		<string>UIInterfaceOrientationLandscapeLeft</string>
		<string>UIInterfaceOrientationLandscapeRight</string>
	</array>
	<key>UISupportedInterfaceOrientations~ipad</key>
	<array>
		<string>UIInterfaceOrientationPortrait</string>
		<string>UIInterfaceOrientationPortraitUpsideDown</string>
		<string>UIInterfaceOrientationLandscapeLeft</string>
		<string>UIInterfaceOrientationLandscapeRight</string>
	</array>
</dict>
</plist>
`,
  );

  write(
    `iosApp/${toolPascal}/PrivacyInfo.xcprivacy`,
    `<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
	<key>NSPrivacyAccessedAPITypes</key>
	<array/>
	<key>NSPrivacyCollectedDataTypes</key>
	<array/>
	<key>NSPrivacyTracking</key>
	<false/>
	<key>NSPrivacyTrackingDomains</key>
	<array/>
</dict>
</plist>
`,
  );

  write(
    `iosApp/${toolPascal}/AppIcon.icon/Assets/glyph.svg`,
    `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1024 1024">
  <rect x="272" y="272" width="480" height="480" rx="112" fill="#FFFFFF"/>
</svg>
`,
  );

  write(
    `iosApp/${toolPascal}/AppIcon.icon/icon.json`,
    `{
  "fill": {
    "linear-gradient": [
      "extended-srgb:0.15,0.45,0.95,1.0",
      "extended-srgb:0.08,0.24,0.72,1.0"
    ],
    "orientation": {
      "start": { "x": 0.5, "y": 0 },
      "stop": { "x": 0.5, "y": 1 }
    }
  },
  "groups": [
    {
      "layers": [
        {
          "image-name": "glyph.svg",
          "name": "glyph"
        }
      ],
      "shadow": {
        "kind": "layer-color",
        "opacity": 0.3
      },
      "translucency": {
        "enabled": true,
        "value": 0.5
      }
    }
  ],
  "supported-platforms": {
    "squares": "shared"
  }
}
`,
  );

  write(
    `iosApp/${toolPascal}/${toolPascal}App.swift`,
    `import PlainOssUI
import SwiftUI
import ${toolPascal}Kit

@main
struct ${toolPascal}App: App {
    @State private var observer: StoreObserver<${toolPascal}State>

    private let store: ${toolPascal}Store

    init() {
        let store = ${toolPascal}Store()
        self.store = store
        _observer = State(
            initialValue: StoreObserver(
                initialState: store.state.value,
                states: store.state
            )
        )
    }

    var body: some Scene {
        WindowGroup {
            ContentView(
                state: observer.state,
                onInputChanged: { text in
                    store.dispatch(action: ${toolPascal}ActionSetInput(text: text))
                }
            )
        }
    }
}
`,
  );

  write(
    `iosApp/${toolPascal}/ContentView.swift`,
    `import PlainOssUI
import SwiftUI
import ${toolPascal}Kit

struct ContentView: View {
    let state: ${toolPascal}State
    let onInputChanged: (String) -> Void

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                Text(String(localized: "app_name"))
                    .font(.largeTitle.bold())
                Text(String(localized: "tagline"))
                    .foregroundStyle(.secondary)

                VStack(alignment: .leading, spacing: 8) {
                    Text(String(localized: "input_label"))
                        .font(.subheadline.weight(.medium))
                    TextField(
                        "",
                        text: Binding(
                            get: { state.inputText },
                            set: { onInputChanged($0) }
                        )
                    )
                    .keyboardType(.decimalPad)
                    .textFieldStyle(.roundedBorder)

                    Text(
                        state.result == nil
                            ? String(localized: "input_error")
                            : String(localized: "input_hint")
                    )
                    .font(.footnote)
                    .foregroundStyle(state.result == nil ? .red : .secondary)
                }
                .padding()
                .plainGlassSurface()

                Text(resultText)
                    .font(.title2.weight(.semibold))
            }
            .padding(24)
            .readableWidth()
        }
        .background(Color(.systemGroupedBackground))
    }

    private var resultText: String {
        guard let value = state.result?.doubleValue else {
            return String(localized: "result_empty")
        }
        let format = String(localized: "result_value")
        return String(format: format, "\\(value)")
    }
}
`,
  );

  write(
    `iosApp/${toolPascal}Tests/SnapshotTests.swift`,
    `import PlainOssSnapshotTesting
import SwiftUI
import XCTest
@testable import ${toolPascal}
import ${toolPascal}Kit

final class SnapshotTests: XCTestCase {
    @MainActor
    func testAppStoreAndAccessibilitySnapshots() throws {
        let state = ${toolPascal}State(inputText: "10", result: KotlinDouble(value: 10.0))
        for device in SnapshotDevice.allCases {
            for preset in SnapshotPreset.standardMatrix {
                try SnapshotHarness.capture(
                    name: "${toolKebab}",
                    device: device,
                    preset: preset,
                    testCase: self
                ) {
                    ContentView(state: state, onInputChanged: { _ in })
                }
            }
        }
    }
}
`,
  );

  write(
    ".gitignore",
    `.gradle/
.kotlin/
**/build/
local.properties
.idea/
*.iml
*.apk
*.aab
iosApp/*.xcodeproj/
iosApp/DerivedData/
`,
  );

  write(
    "README.md",
    `# ${toolTitle} Mobile

Agent-native Kotlin Multiplatform app with shared MVI core logic in \`shared/\`, Jetpack Compose Material 3 + Roborazzi in \`androidApp/\`, and native SwiftUI (iOS 17+ / iOS 26 Liquid Glass via \`PlainOssUI\`) + XcodeGen in \`iosApp/\`.

## Verification

\`\`\`bash
# Canonical strings check
python3 ../../tools/i18n/generate_strings.py --check --app .

# Android tests, Roborazzi snapshots, lint, and release bundle
./gradlew :shared:jvmTest :androidApp:testDebugUnitTest :androidApp:verifyRoborazziDebug :androidApp:lintRelease :androidApp:assembleDebug

# iOS Xcode project & tests
cd iosApp && xcodegen generate
\`\`\`
`,
  );
}
