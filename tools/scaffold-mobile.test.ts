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
  for (const file of ["gradlew", "gradlew.bat"]) {
    cpSync(
      path.join(repoRoot, "apps/ar-ruler-mobile", file),
      path.join(root, "apps/ar-ruler-mobile", file),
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
  cpSync(
    path.join(repoRoot, "packages/ios-foundation"),
    path.join(root, "packages/ios-foundation"),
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

test("scaffoldMobile generates clean agent-native KMP, Compose+Roborazzi, i18n, and SwiftUI+XcodeGen templates", () => {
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
      /include\(":shared", ":androidApp", ":kmp-foundation", ":kmp-foundation-compose"\)/,
    );
    assert.match(
      settings,
      /project\(":kmp-foundation"\)\.projectDir = file\("\.\.\/\.\.\/packages\/kmp-foundation"\)/,
    );
    assert.match(
      settings,
      /project\(":kmp-foundation-compose"\)\.projectDir = file\("\.\.\/\.\.\/packages\/kmp-foundation\/compose"\)/,
    );
    assert.doesNotMatch(
      settings,
      /:ui|:kmp-foundation-(ui|testing)|ar-ruler-mobile/,
    );

    const sharedBuild = readFileSync(
      path.join(mobileDir, "shared/build.gradle.kts"),
      "utf8",
    );
    assert.match(sharedBuild, /id\("plainoss\.kmp\.apple\.framework"\)/);
    assert.match(
      sharedBuild,
      /namespace = "app\.plainoss\.unitconverter\.shared"/,
    );

    const androidBuild = readFileSync(
      path.join(mobileDir, "androidApp/build.gradle.kts"),
      "utf8",
    );
    assert.match(androidBuild, /id\("plainoss\.android\.app"\)/);
    assert.match(androidBuild, /id\("plainoss\.android\.roborazzi"\)/);
    assert.match(androidBuild, /namespace = "app\.plainoss\.unitconverter"/);
    assert.match(
      androidBuild,
      /applicationId = "app\.plainoss\.unitconverter"/,
    );
    assert.match(androidBuild, /implementation\(project\(":shared"\)\)/);
    assert.match(
      androidBuild,
      /implementation\(project\(":kmp-foundation-compose"\)\)/,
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

    assert.ok(
      existsSync(path.join(mobileDir, "i18n/en.json")),
      "Expected canonical i18n/en.json",
    );
    assert.ok(
      existsSync(
        path.join(
          mobileDir,
          "androidApp/src/test/resources/robolectric.properties",
        ),
      ),
    );
    assert.ok(
      existsSync(
        path.join(
          mobileDir,
          "androidApp/src/test/kotlin/app/plainoss/unitconverter/SnapshotTest.kt",
        ),
      ),
    );

    const projectYml = readFileSync(
      path.join(mobileDir, "iosApp/project.yml"),
      "utf8",
    );
    assert.match(projectYml, /PlainOssUI/);
    assert.match(projectYml, /PlainOssSnapshotTesting/);
    assert.match(projectYml, /UnitConverterKit/);
    assert.match(projectYml, /fileTypes:\n\s+icon:\n\s+file: true/);

    assert.ok(
      existsSync(
        path.join(mobileDir, "iosApp/UnitConverter/Localizable.xcstrings"),
      ),
    );
    assert.ok(
      existsSync(
        path.join(mobileDir, "iosApp/UnitConverter/AppIcon.icon/icon.json"),
      ),
    );
    assert.ok(
      existsSync(
        path.join(mobileDir, "iosApp/UnitConverterTests/SnapshotTests.swift"),
      ),
    );
  } finally {
    rmSync(root, { recursive: true, force: true });
  }
});
