ASSET_DIR ?= assets
RESOURCE_DIR ?= resources
SDK ?= $(if $(ANDROID_HOME),$(ANDROID_HOME),$(HOME)/Android/Sdk)
ADB ?= $(SDK)/platform-tools/adb
SERIAL ?=
DEVICE = $(if $(SERIAL),-s $(SERIAL))
PLATFORM ?= android-37.0
BUILD_TOOLS ?= 36.0.0
JAVA ?= java
JAVAC ?= javac
OUT := build
SIGNING_KEY ?= $(OUT)/debug.keystore
BT := $(SDK)/build-tools/$(BUILD_TOOLS)
ANDROID_JAR := $(SDK)/platforms/$(PLATFORM)/android.jar
APP_SOURCES := $(wildcard src/org/ax1/sentinel/*.java)
ART := $(wildcard $(ASSET_DIR)/images/*.png $(ASSET_DIR)/images/*.json $(ASSET_DIR)/models/*.ply $(ASSET_DIR)/models/*.json)
WAV := $(wildcard audio/*.wav)
.DEFAULT_GOAL := all
.PHONY: all install clean
all: $(OUT)/TheSentinel-debug.apk

$(OUT)/tools/VectorAsset.class: tools/VectorAsset.java
	mkdir -p $(OUT)/tools
	$(JAVAC) -d $(OUT)/tools $<

$(OUT)/vector/title_mountains.xml: $(ASSET_DIR)/images/title-mountains.svg $(OUT)/tools/VectorAsset.class
	$(JAVA) -cp $(OUT)/tools VectorAsset $< $@

$(OUT)/resources.ap_: Makefile AndroidManifest.xml $(wildcard res/values/* res/drawable/*) $(OUT)/vector/title_mountains.xml $(ART) $(WAV) $(ASSET_DIR)/images $(ASSET_DIR)/models audio $(RESOURCE_DIR)/Skybox.bin $(RESOURCE_DIR)/Tfinal.bin
	@test -f audio/intro.wav || (echo 'Missing checked-in audio assets; see README.md'; exit 1)
	rm -rf $(OUT)/res $(OUT)/assets
	mkdir -p $(OUT)/res/drawable $(OUT)/res/values $(OUT)/assets/images $(OUT)/assets/models $(OUT)/assets/original $(OUT)/res/raw $(OUT)/generated
	cp $(OUT)/vector/title_mountains.xml $(OUT)/res/drawable/
	cp res/drawable/* $(OUT)/res/drawable/
	cp res/values/* $(OUT)/res/values/
	cp $(ASSET_DIR)/images/*.png $(ASSET_DIR)/images/*.json $(OUT)/assets/images/
	cp $(ASSET_DIR)/models/*.ply $(ASSET_DIR)/models/*.json $(OUT)/assets/models/
	cp $(RESOURCE_DIR)/Skybox.bin $(RESOURCE_DIR)/Tfinal.bin $(OUT)/assets/original/
	cp audio/*.wav $(OUT)/res/raw/
	$(BT)/aapt2 compile --dir $(OUT)/res -o $(OUT)/compiled.zip
	$(BT)/aapt2 link -o $@ -I $(ANDROID_JAR) --manifest AndroidManifest.xml --java $(OUT)/generated -A $(OUT)/assets -0 wav $(OUT)/compiled.zip

$(OUT)/classes.dex: $(APP_SOURCES) $(OUT)/resources.ap_
	mkdir -p $(OUT)/classes $(OUT)/dex
	$(JAVAC) --release 8 -Xlint:-options -cp $(ANDROID_JAR) -d $(OUT)/classes $(APP_SOURCES) $(OUT)/generated/org/ax1/sentinel/R.java
	$(BT)/d8 --lib $(ANDROID_JAR) --min-api 26 --output $(OUT)/dex $$(find $(OUT)/classes -name '*.class')
	cp $(OUT)/dex/classes.dex $@

$(SIGNING_KEY):
	mkdir -p $(dir $@)
	keytool -genkeypair -keystore $@ -storepass android -keypass android -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 -dname 'CN=Android Debug,O=Sentinel,C=GB'

$(OUT)/TheSentinel-debug.apk: $(OUT)/classes.dex $(OUT)/resources.ap_ $(SIGNING_KEY)
	cp $(OUT)/resources.ap_ $(OUT)/unsigned.apk
	cd $(OUT) && zip -q unsigned.apk classes.dex
	$(BT)/zipalign -f 4 $(OUT)/unsigned.apk $(OUT)/aligned.apk
	$(BT)/apksigner sign --ks $(SIGNING_KEY) --ks-pass pass:android --key-pass pass:android --out $@ $(OUT)/aligned.apk
	$(BT)/apksigner verify $@
	$(BT)/zipalign -c 4 $@

install: all
	$(ADB) $(DEVICE) install --no-incremental -r $(OUT)/TheSentinel-debug.apk

# Keep the signing key across cleans so debug updates remain installable.
clean:
	if test -d $(OUT); then find $(OUT) -mindepth 1 -maxdepth 1 ! -name debug.keystore -exec rm -rf {} +; fi
