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
