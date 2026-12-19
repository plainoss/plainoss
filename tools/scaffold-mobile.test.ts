import assert from "node:assert/strict";
import {
  cpSync,
  existsSync,
  mkdtempSync,
  readFileSync,
  rmSync,
  statSync,
} from "node:fs";
import { tmpdir } from "node:os";
import * as path from "node:path";
import { test } from "node:test";
import { scaffoldMobile, validateMobileTemplate } from "./scaffold-mobile";

const repoRoot = path.resolve(__dirname, "..");

function copyTemplateRoot(): string {
  const root = mkdtempSync(path.join(tmpdir(), "plainoss-scaffold-"));
  cpSync(
    path.join(repoRoot, "apps/ar-ruler-mobile/gradle"),
    path.join(root, "apps/ar-ruler-mobile/gradle"),
    { recursive: true },
  );
  for (const file of [
    "settings.gradle.kts",
    "build.gradle.kts",
    "gradle.properties",
    "gradlew",
    "gradlew.bat",
    "shared/build.gradle.kts",
    "androidApp/build.gradle.kts",
    "androidApp/proguard-rules.pro",
  ]) {
    cpSync(
      path.join(repoRoot, "apps/ar-ruler-mobile", file),
      path.join(root, "apps/ar-ruler-mobile", file),
      { recursive: true },
    );
  }
  cpSync(
    path.join(repoRoot, "mobile-build-logic"),
    path.join(root, "mobile-build-logic"),
    { recursive: true },
  );
  cpSync(
    path.join(repoRoot, "packages/kmp-foundation"),
    path.join(root, "packages/kmp-foundation"),
    { recursive: true },
  );
  return root;
}

test("validateMobileTemplate passes against the repository root", () => {
  assert.doesNotThrow(() => validateMobileTemplate(repoRoot));
});

test("validateMobileTemplate fails when shared Gradle references are missing", () => {
  const root = copyTemplateRoot();
  try {
    rmSync(path.join(root, "mobile-build-logic/gradle/libs.versions.toml"));
    assert.throws(
      () => validateMobileTemplate(root),
      /Missing native scaffold reference:.*libs\.versions\.toml/,
    );
  } finally {
    rmSync(root, { recursive: true, force: true });
  }
});

test("scaffoldMobile wires mobile-build-logic and kmp-foundation without AR or :ui artifacts", () => {
  const root = copyTemplateRoot();
  try {
    validateMobileTemplate(root);
    scaffoldMobile({
      rootDir: root,
      toolKebab: "unit-converter",
      toolPascal: "UnitConverter",
      toolTitle: "Unit Converter",
      toolClean: "unitconverter",
    });

    const mobileDir = path.join(root, "apps/unit-converter-mobile");
    assert.equal(
      existsSync(path.join(mobileDir, "gradle/libs.versions.toml")),
      false,
    );
    assert.ok((statSync(path.join(mobileDir, "gradlew")).mode & 0o111) !== 0);

    const settings = readFileSync(
      path.join(mobileDir, "settings.gradle.kts"),
      "utf8",
    );
    assert.match(settings, /includeBuild\("\.\.\/\.\.\/mobile-build-logic"\)/);
    assert.match(
      settings,
      /from\(files\("\.\.\/\.\.\/mobile-build-logic\/gradle\/libs\.versions\.toml"\)\)/,
    );
    assert.match(settings, /rootProject\.name = "unit-converter-mobile"/);
    assert.match(
      settings,
      /include\(":shared", ":androidApp", ":kmp-foundation"\)/,
    );
    assert.match(
      settings,
      /project\(":kmp-foundation"\)\.projectDir = file\("\.\.\/\.\.\/packages\/kmp-foundation"\)/,
    );
    assert.doesNotMatch(
      settings,
      /:ui|:kmp-foundation-(ui|testing)|ar-ruler-mobile/,
    );

    const sharedBuild = readFileSync(
      path.join(mobileDir, "shared/build.gradle.kts"),
      "utf8",
    );
    assert.match(sharedBuild, /id\("plainoss\.kmp\.shared"\)/);
    assert.match(
      sharedBuild,
      /namespace = "app\.plainoss\.unitconverter\.shared"/,
    );

    const androidBuild = readFileSync(
      path.join(mobileDir, "androidApp/build.gradle.kts"),
      "utf8",
    );
    assert.match(androidBuild, /id\("plainoss\.android\.app"\)/);
    assert.match(androidBuild, /namespace = "app\.plainoss\.unitconverter"/);
    assert.match(
      androidBuild,
      /applicationId = "app\.plainoss\.unitconverter"/,
    );
    assert.match(androidBuild, /implementation\(project\(":shared"\)\)/);
    assert.doesNotMatch(
      androidBuild,
      /project\(":ui"\)|arCore|google\.arcore|arruler|buildTypes/,
    );

    const catalog = readFileSync(
      path.join(root, "mobile-build-logic/gradle/libs.versions.toml"),
      "utf8",
    );
    for (const [, accessor] of androidBuild.matchAll(/libs\.([a-z0-9.]+)/g)) {
      if (!accessor) continue;
      const tomlKey = accessor.replaceAll(".", "-");
      assert.match(
        catalog,
        new RegExp(`^${tomlKey}\\s*=`, "m"),
        `Catalog entry missing for libs.${accessor}`,
      );
    }

    const sharedSource = readFileSync(
      path.join(
        mobileDir,
        "shared/src/commonMain/kotlin/app/plainoss/unitconverter/core/UnitConverter.kt",
      ),
      "utf8",
    );
    assert.match(sharedSource, /fun computeUnitConverter\(input: Double\)/);

    const mainActivity = readFileSync(
      path.join(
        mobileDir,
        "androidApp/src/main/kotlin/app/plainoss/unitconverter/MainActivity.kt",
      ),
      "utf8",
    );
    assert.match(
      mainActivity,
      /import app\.plainoss\.unitconverter\.core\.computeUnitConverter/,
    );
    assert.ok(
      existsSync(
        path.join(
          mobileDir,
          "androidApp/src/main/res/xml/data_extraction_rules.xml",
        ),
      ),
    );
  } finally {
    rmSync(root, { recursive: true, force: true });
  }
});
