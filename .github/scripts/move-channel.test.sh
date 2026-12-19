#!/usr/bin/env bash
# Tests move-channel.sh against a temporary bare remote. Offline, a few seconds:
#   bash .github/scripts/move-channel.test.sh
set -euo pipefail

SCRIPT=$(cd "$(dirname "$0")" && pwd)/move-channel.sh
REAL_GIT=$(command -v git)
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
export GIT_AUTHOR_NAME=test GIT_AUTHOR_EMAIL=test@example.invalid
export GIT_COMMITTER_NAME=test GIT_COMMITTER_EMAIL=test@example.invalid
export GIT_CONFIG_GLOBAL=/dev/null

failures=0
check() { # check <description> <actual> <expected>
  if [[ $2 == "$3" ]]; then echo "ok   $1"; else echo "FAIL $1: got '$2', want '$3'"; failures=$((failures + 1)); fi
}

git init -q --bare -b master "$tmp/remote.git"
git clone -q "$tmp/remote.git" "$tmp/work" 2>/dev/null
cd "$tmp/work"

# release <tag> <version>: a commit with both npm packages at <version>, tagged and pushed.
release() {
  for pkg in js react-native; do
    mkdir -p "$pkg"
    printf '{ "name": "@test/%s", "version": "%s" }\n' "$pkg" "$2" > "$pkg/package.json"
  done
  mkdir -p flutter && echo "$2" > flutter/VERSION
  git add -A && git commit -qm "$1" && git tag "$1" && git push -q origin HEAD:master "$1"
}
move() { bash "$SCRIPT" "$@" 2>&1; }
channel() { git ls-remote --heads origin "$1" | cut -f1; }
commit_of() { git rev-parse "$1^{commit}"; }

# --- full-repository channel
release flutter-v0.2.0 0.2.0
release flutter-v0.2.1 0.2.1
move flutter-v0.2.0 > /dev/null
check "an older tag's run moves the channel to the newest release" "$(channel flutter-v0)" "$(commit_of flutter-v0.2.1)"

out=$(move flutter-v0.2.1)
check "a repeated run changes nothing" "$out" "flutter-v0 already holds flutter-v0.2.1"

release flutter-v0.3.0-beta 0.3.0-beta
move flutter-v0.2.1 > /dev/null
check "a pre-release tag never becomes the channel" "$(channel flutter-v0)" "$(commit_of flutter-v0.2.1)"
check "a pre-release tag's run moves nothing" "$(move flutter-v0.3.0-beta)" \
  "flutter-v0.3.0-beta is not a release tag; no channel moves"

git commit -q --allow-empty -m local && git tag flutter-v0.4.0
move flutter-v0.2.1 > /dev/null
check "a tag only in the checkout is ignored" "$(channel flutter-v0)" "$(commit_of flutter-v0.2.1)"
git tag -d flutter-v0.4.0 > /dev/null && git reset -q --hard HEAD~1

git push -q origin :refs/tags/flutter-v0.3.0-beta :refs/tags/flutter-v0.2.1
move flutter-v0.2.0 > /dev/null
check "deleting the newest tag on the remote takes the channel back" "$(channel flutter-v0)" "$(commit_of flutter-v0.2.0)"
git push -q origin flutter-v0.2.1

move flutter-v1.0.0 > /dev/null
check "a major with no release on the remote creates no channel" "$(channel flutter-v1)" ""

# --- a run whose view goes stale: another release moves the channel after it lists the tags
release flutter-v0.5.0 0.5.0
mkdir -p "$tmp/bin"
cat > "$tmp/bin/git" <<EOF
#!/usr/bin/env bash
"$REAL_GIT" "\$@"; status=\$?
if [[ \$1 == ls-remote && ! -e "$tmp/raced" ]]; then
  touch "$tmp/raced"
  (cd "$tmp/work" && PATH="${PATH}" && release flutter-v0.6.0 0.6.0 && bash "$SCRIPT" flutter-v0.6.0) > /dev/null 2>&1
fi
exit \$status
EOF
chmod +x "$tmp/bin/git"
export -f release
out=$(PATH="$tmp/bin:$PATH" move flutter-v0.5.0)
check "the stale run's push is refused and it retries" "$(grep -c 'moved meanwhile; retrying' <<< "$out")" "1"
check "after the race the channel holds the newest release" "$(channel flutter-v0)" "$(commit_of flutter-v0.6.0)"

# --- npm channels: the package folder at the root, installable and upgradable with npm
git tag js-v0.6.0 && git tag react-native-v0.6.0 && git push -q origin js-v0.6.0 react-native-v0.6.0
for pkg in js react-native; do
  move "$pkg-v0.6.0" > /dev/null
  check "$pkg channel holds the package folder at its root" \
    "$(git show "$(channel "$pkg-v0"):package.json" | grep -o '"version": "[^"]*"')" '"version": "0.6.0"'
done

if command -v npm > /dev/null; then
  app="$tmp/app"
  mkdir -p "$app" && echo '{ "name": "app", "version": "1.0.0" }' > "$app/package.json"
  install() { (cd "$app" && npm install -q --no-audit --no-fund --ignore-scripts "git+file://$tmp/remote.git#$1" > /dev/null 2>&1); }
  installed() { node -p "require('$app/node_modules/@test/$1/package.json').version"; }
  install js-v0 && install react-native-v0
  check "npm installs the js channel" "$(installed js)" "0.6.0"
  check "npm installs the react-native channel" "$(installed react-native)" "0.6.0"

  release js-v0.7.0 0.7.0 && move js-v0.7.0 > /dev/null
  git tag react-native-v0.7.0 && git push -q origin react-native-v0.7.0 && move react-native-v0.7.0 > /dev/null
  check "each release adds one commit to the npm channel" "$(git rev-list --count "$(channel js-v0)")" "2"
  install js-v0 && install react-native-v0
  check "rerunning the install upgrades the js package" "$(installed js)" "0.7.0"
  check "rerunning the install upgrades the react-native package" "$(installed react-native)" "0.7.0"
  check "the lockfile records the new js channel commit" \
    "$(grep -c "$(channel js-v0)" "$app/package-lock.json")" "1"
else
  echo "skip npm install checks: no npm"
fi

if ((failures)); then echo "$failures failed"; exit 1; fi
echo "all passed"
