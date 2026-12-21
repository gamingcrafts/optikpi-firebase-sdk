#!/usr/bin/env bash
# Moves a release tag's channel branch, {platform}-v{major}, to the newest release of that major.
# Apps pin the channel, so a release reaches them with no change to their files: they only refresh
# the dependency.
#
#   move-channel.sh <tag> [remote]
#
# The tag only names the channel: every run moves it to the newest plain release tag (no
# pre-release suffix) of the major, read fresh from the remote, and pushes with a lease. So runs
# for several releases can go in any order or at once, and a fix tagged for an older minor never
# takes the channel back.
set -euo pipefail

tag=$1
remote=${2:-origin}

if [[ ! $tag =~ ^(js|flutter|react-native|java-android|ios-extension)-v([0-9]+)\.[0-9]+\.[0-9]+$ ]]; then
  echo "$tag is not a release tag; no channel moves"
  exit 0
fi
platform=${BASH_REMATCH[1]}
channel=$platform-v${BASH_REMATCH[2]}
export GIT_AUTHOR_NAME=optikpi-release GIT_AUTHOR_EMAIL=release@optikpi.invalid
export GIT_COMMITTER_NAME=optikpi-release GIT_COMMITTER_EMAIL=release@optikpi.invalid

for attempt in 1 2 3 4 5; do
  # The channel first, then the tags. A channel only ever moves to a tag pushed before it moved,
  # so a move before this read brings its tag into the fetch below, and a move after it fails
  # the lease. Read the other way round, a run could see a newer channel but older tags, and the
  # lease would let it take the channel back.
  git update-ref -d "refs/remotes/$remote/$channel" 2>/dev/null || true
  git fetch -q "$remote" "+refs/heads/$channel:refs/remotes/$remote/$channel" 2>/dev/null || true
  current=$(git rev-parse -q --verify "refs/remotes/$remote/$channel^{commit}" || true)
  # The newest release as the remote lists it, not the local tags: a tag deleted on the remote
  # stays in a checkout, and one made locally was never released. (A bad release is taken back by
  # moving the channel by hand, never by deleting its tag: README, "Taking a release back".)
  listed=$(git ls-remote --tags --refs "$remote" | awk '{ sub("refs/tags/", "", $2); print $2, $1 }' |
    grep -E "^$channel\.[0-9]+\.[0-9]+ " | sort -V | tail -1 || true)
  if [[ -z $listed ]]; then
    echo "no release of $channel on $remote; nothing to move"
    exit 0
  fi
  latest=${listed% *}
  git fetch -q --force "$remote" "refs/tags/$latest:refs/tags/$latest"
  if [[ $(git rev-parse "refs/tags/$latest") != "${listed#* }" ]]; then
    echo "$latest changed while it was read; retrying ($attempt)"
    sleep $((attempt * 2))
    continue
  fi

  case $platform in
    js | react-native)
      # npm can't install a folder of a git repository, so these channels hold the package
      # folder at their root. Each release is a new commit on the channel, so it only moves
      # forward.
      tree=$(git rev-parse "$latest^{commit}:$platform")
      if [[ -n $current && $(git rev-parse "$current^{tree}") == "$tree" ]]; then
        echo "$channel already holds $latest"
        exit 0
      fi
      commit=$(git commit-tree "$tree" ${current:+-p "$current"} -m "$latest")
      ;;
    *)
      # The whole repository: Flutter and Java build the shared ../../android-rich sources, and
      # the iOS extension is the root Package.swift.
      commit=$(git rev-parse "$latest^{commit}")
      if [[ $current == "$commit" ]]; then
        echo "$channel already holds $latest"
        exit 0
      fi
      ;;
  esac

  # The lease fails if another run moved the channel since it was read: read again and retry.
  if git push -q --force-with-lease="refs/heads/$channel:$current" "$remote" "$commit:refs/heads/$channel"; then
    echo "$channel -> $latest ($commit)"
    exit 0
  fi
  echo "$channel moved meanwhile; retrying ($attempt)"
  sleep $((attempt * 2))
done

echo "could not move $channel" >&2
exit 1
