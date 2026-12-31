#define DISCORDPP_IMPLEMENTATION
#include <discord_partner_sdk/discordpp.h>
#include <android/log.h>
#include <jni.h>
#include <ctime>
#include <memory>
#include <string>

static std::shared_ptr<discordpp::Client> client;

static std::string toString(JNIEnv *env, jstring s) {
    const char *chars = env->GetStringUTFChars(s, nullptr);
    std::string out(chars);
    env->ReleaseStringUTFChars(s, chars);
    return out;
}

#define JNI_FN(name) Java_com_movtery_zalithlauncher_discord_DiscordPresence_##name

extern "C" JNIEXPORT void JNICALL
JNI_FN(nativeInit)(JNIEnv *, jobject, jlong appId) {
    client = std::make_shared<discordpp::Client>();
    client->SetApplicationId(static_cast<uint64_t>(appId));
}

extern "C" JNIEXPORT void JNICALL
JNI_FN(nativeUpdate)(JNIEnv *env, jobject, jstring details, jstring state) {
    if (!client) return;
    discordpp::Activity activity;
    activity.SetType(discordpp::ActivityTypes::Playing);
    activity.SetDetails(toString(env, details));
    activity.SetState(toString(env, state));
    activity.SetName("Doctor Craft");
    discordpp::ActivityAssets assets;
    assets.SetLargeImage("logo");
    assets.SetLargeText("Doctor Craft");
    activity.SetAssets(assets);

    discordpp::ActivityTimestamps timestamps;
    timestamps.SetStart(time(nullptr));
    activity.SetTimestamps(timestamps);

    client->UpdateRichPresence(activity, [](const discordpp::ClientResult &result) {
        if (!result.Successful()) {
            __android_log_print(ANDROID_LOG_ERROR, "DiscordPresence", "%s",
                                result.ToString().c_str());
        }
    });
}

extern "C" JNIEXPORT void JNICALL
JNI_FN(nativeClear)(JNIEnv *, jobject) {
    if (client) client->ClearRichPresence();
}

extern "C" JNIEXPORT void JNICALL
JNI_FN(nativeRunCallbacks)(JNIEnv *, jobject) {
    discordpp::RunCallbacks();
}
