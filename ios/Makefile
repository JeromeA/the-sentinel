PYTHON ?= python3
CC ?= cc
TEAM ?=
.DEFAULT_GOAL := all
.PHONY: all prepare device clean
prepare:
	$(PYTHON) tools/prepare.py

# Simulator build is unsigned; physical-device signing uses your Apple development team.
all: prepare
	@command -v xcodebuild >/dev/null || { echo 'Building iOS requires Xcode on macOS; assets/project are prepared.'; exit 1; }
	xcodebuild -project TheSentinel.xcodeproj -scheme TheSentinel -configuration Debug -sdk iphonesimulator -destination 'generic/platform=iOS Simulator' -derivedDataPath build/xcode CODE_SIGNING_ALLOWED=NO build

device: prepare
	@test -n "$(TEAM)" || { echo 'Set TEAM to your Apple development team ID, or select a team in Xcode.'; exit 1; }
	xcodebuild -project TheSentinel.xcodeproj -scheme TheSentinel -configuration Debug -sdk iphoneos -destination 'generic/platform=iOS' -derivedDataPath build/xcode DEVELOPMENT_TEAM=$(TEAM) build

clean:
	rm -rf build
