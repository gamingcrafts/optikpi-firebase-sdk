#!/usr/bin/env bash
# Moves a release tag's channel branch, {platform}-v{major}, to that release. Apps pin the channel,
# so a release reaches them with no change to their files: they only refresh the dependency.
#
#   move-channel.sh <tag> [remote]
#
# Only a plain release tag (no pre-release suffix) that is the newest of its major moves the
# channel, so tagging a fix for an older minor never takes the channel back.
set -euo pipefail

tag=$1
remote=${2:-origin}

if [[ ! $tag =~ ^(js|flutter|react-native|java-android|ios-extension)-v([0-9]+)\.[0-9]+\.[0-9]+$ ]]; then
  echo "$tag is not a release tag; no channel moves"
  exit 0
fi
platform=${BASH_REMATCH[1]}
channel=$platform-v${BASH_REMATCH[2]}

latest=$(git tag -l "$channel.*" | grep -E "^$channel\.[0-9]+\.[0-9]+$" | sort -V | tail -1)
if [[ $tag != "$latest" ]]; then
  echo "$tag is older than $latest; $channel stays"
  exit 0
fi

case $platform in
  js | react-native)
    # npm can't install a folder of a git repository, so these channels hold the package folder
    # at their root. Each release is a new commit on the channel, so it only moves forward.
    git fetch -q "$remote" "+refs/heads/$channel:refs/remotes/$remote/$channel" 2>/dev/null || true
    parent=$(git rev-parse -q --verify "refs/remotes/$remote/$channel^{commit}" || true)
    tree=$(git rev-parse "$tag^{commit}:$platform")
    if [[ -n $parent && $(git rev-parse "$parent^{tree}") == "$tree" ]]; then
      echo "$channel already holds $tag"
      exit 0
    fi
    commit=$(GIT_AUTHOR_NAME=optikpi-release GIT_AUTHOR_EMAIL=release@optikpi.invalid \
      GIT_COMMITTER_NAME=optikpi-release GIT_COMMITTER_EMAIL=release@optikpi.invalid \
      git commit-tree "$tree" ${parent:+-p "$parent"} -m "$tag")
    ;;
  *)
    # The whole repository: Flutter and Java build the shared ../../android-rich sources, and the
    # iOS extension is the root Package.swift.
    commit=$(git rev-parse "$tag^{commit}")
    ;;
esac

git push --force "$remote" "$commit:refs/heads/$channel"
echo "$channel -> $tag ($commit)"
