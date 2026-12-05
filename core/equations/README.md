# MoonCast openphairplay

Regenerate the Java sources from this directory:

~~~sh
python3 generate_openphairplay_lookups.py
python3 compile_to_java.py openphairplay-n-semantic.json \
    ../src/main/java/tv/mooncast/receiver/protocol/OpenPhairPlayDirectComputation.java
~~~

Run `./gradlew :core:test` from the repository root.
