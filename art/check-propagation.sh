#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
classes=$(mktemp -d)
trap 'rm -r "$classes"' EXIT
javac -d "$classes" \
 src/main/java/radio/PropagationProfile.java src/main/java/radio/ReceiverNoise.java \
 src/main/java/radio/RainAttenuation.java src/main/java/radio/RfDetail.java src/main/java/radio/LinkMath.java \
 src/main/java/radio/audio/ChannelRules.java src/main/java/radio/audio/CwTone.java \
 src/main/java/radio/audio/ComplexMixer.java src/main/java/radio/audio/DelaySpread.java \
 src/main/java/radio/audio/Hilbert.java src/main/java/radio/audio/AntiAlias.java \
 src/main/java/radio/aprs/*.java src/test/java/radio/aprs/AprsSelfTest.java src/test/java/radio/Propagation32SelfTest.java
java -cp "$classes" radio.Propagation32SelfTest
