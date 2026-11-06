# Videomator — ProGuard/R8 rules for the release build.
#
# The app uses only platform APIs (MediaExtractor/MediaCodec/MediaMuxer/
# AudioRecord/AudioTrack) and reflection-free libraries (Gson works on the
# data classes without custom rules thanks to the no-arg constructors and
# @Keep-free field names), so no keep rules are required.
#
# Gson note: keep the model classes' fields — R8 keeps them automatically
# because they are serialized via reflection... to be safe against field
# renaming, the models are kept explicitly below.

-keep class org.videomator.domain.model.** { *; }
-keep class org.videomator.data.repository.ProjectFileStore { *; }

# Gson: preserve generic signatures, otherwise TypeToken-based lookups fail
# in release builds with "TypeToken must be created with a type argument"
-keepattributes Signature
-keep class com.google.gson.reflect.TypeToken { *; }

# Kotlin coroutines metadata
-keep class kotlin.coroutines.** { *; }
