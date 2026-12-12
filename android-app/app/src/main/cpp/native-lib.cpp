#include <jni.h>
#include <node.h>

#include <cstdlib>
#include <cstring>
#include <vector>

extern "C" JNIEXPORT jint JNICALL
Java_dev_xilon_rea_android_MainActivity_startNodeWithArguments(
    JNIEnv *env, jobject /* activity */, jobjectArray arguments) {
  if (arguments == nullptr) return static_cast<jint>(1);
  const jsize argc = env->GetArrayLength(arguments);
  if (argc <= 0) return static_cast<jint>(1);

  std::vector<jstring> javaArgs;
  javaArgs.reserve(static_cast<size_t>(argc));
  size_t bytes = 0;
  for (jsize i = 0; i < argc; ++i) {
    auto arg = static_cast<jstring>(env->GetObjectArrayElement(arguments, i));
    if (arg == nullptr) return static_cast<jint>(1);
    javaArgs.push_back(arg);
    const char *utf = env->GetStringUTFChars(arg, nullptr);
    if (utf == nullptr) return static_cast<jint>(1);
    bytes += std::strlen(utf) + 1;
    env->ReleaseStringUTFChars(arg, utf);
  }

  std::vector<char> storage(bytes, '\0');
  std::vector<char *> argv;
  argv.reserve(static_cast<size_t>(argc));
  size_t offset = 0;
  for (jsize i = 0; i < argc; ++i) {
    const char *utf = env->GetStringUTFChars(javaArgs[static_cast<size_t>(i)], nullptr);
    if (utf == nullptr) {
      for (jstring value : javaArgs) env->DeleteLocalRef(value);
      return static_cast<jint>(1);
    }
    const size_t length = std::strlen(utf);
    argv.push_back(storage.data() + offset);
    std::memcpy(storage.data() + offset, utf, length);
    storage[offset + length] = '\0';
    offset += length + 1;
    env->ReleaseStringUTFChars(javaArgs[static_cast<size_t>(i)], utf);
  }
  for (jstring value : javaArgs) env->DeleteLocalRef(value);
  return static_cast<jint>(node::Start(argc, argv.data()));
}
