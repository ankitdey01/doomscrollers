# Native Moonshine code resolves these Java classes and members by name.
-keep class ai.moonshine.voice.JNI { *; }
-keep class ai.moonshine.voice.TranscriberOption { *; }
-keep class ai.moonshine.voice.Transcript { *; }
-keep class ai.moonshine.voice.TranscriptLine { *; }
-keep class ai.moonshine.voice.WordTiming { *; }
-keep class ai.moonshine.voice.SpeakerSpan { *; }
-keep class ai.moonshine.voice.SpeechClip { *; }
-keep class ai.moonshine.voice.TtsChunk { *; }
-keep class ai.moonshine.voice.TtsSynthesisResult { *; }

# Enum names are also persisted, matched against atlas.json or sent to Jev.
-keep enum app.doomscrollers.** { *; }
