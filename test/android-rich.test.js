import test from "node:test";
import assert from "node:assert/strict";
import { readdirSync, readFileSync, statSync } from "node:fs";
import { join, relative } from "node:path";

// The package ships its own copy of ../android-rich (a copied package can't reach the sibling).
const repo = new URL("../../android-rich/src", import.meta.url).pathname;
const copy = new URL("../android-rich/src", import.meta.url).pathname;

function files(dir) {
  return readdirSync(dir).flatMap((name) => {
    const path = join(dir, name);
    return statSync(path).isDirectory() ? files(path) : [path];
  });
}

test("android-rich copy matches the repo's android-rich", () => {
  const repoFiles = files(repo).map((path) => relative(repo, path)).sort();
  assert.deepEqual(files(copy).map((path) => relative(copy, path)).sort(), repoFiles);
  for (const name of repoFiles) {
    assert.ok(readFileSync(join(repo, name)).equals(readFileSync(join(copy, name))), `${name} differs`);
  }
});

test("android-rich views need no theme attributes (the notification panel may not resolve them)", () => {
  const res = join(repo, "main/res");
  for (const path of files(res).filter((path) => path.endsWith(".xml"))) {
    const xml = readFileSync(path, "utf8");
    const name = relative(res, path);
    assert.doesNotMatch(xml, /"\?(android:)?attr\//, `${name} uses a theme attribute`);
    // Its drawables use ?attr/colorControlActivated and ?attr/progressBarCornerRadius.
    assert.doesNotMatch(xml, /Widget\.Material\.ProgressBar/, `${name} uses a Material progress bar style`);
  }
});
