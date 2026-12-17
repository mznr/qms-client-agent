-dontshrink
-dontoptimize
-dontusemixedcaseclassnames
-keepparameternames
-repackageclasses 'com.zafta.client.agent.o'
-allowaccessmodification
-renamesourcefileattribute ProGuard

-dontwarn **
-dontnote module-info,jdk.internal.**
-ignorewarnings

-keepattributes Exceptions,InnerClasses,Signature,EnclosingMethod,MethodParameters,Record,PermittedSubclasses,NestHost,NestMembers,*Annotation*,RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations,RuntimeVisibleTypeAnnotations

# Keep main entry points
-keep public class com.zafta.client.agent.ClientAgentApplication {
    public static void main(java.lang.String[]);
}
-keep public class com.zafta.client.agent.MyGuiApp {
    public static void main(java.lang.String[]);
}

# Preserve serialized models, YAML POJOs, interfaces, auth config, and Feign HTTP client contracts
-keep class com.zafta.client.agent.models.** { *; }
-keep class com.zafta.client.agent.config.pojos.** { *; }
-keep class com.zafta.client.agent.config.ApplicationSettings { *; }
-keep class com.zafta.client.agent.config.QmsAuthProperties { *; }
-keep class com.zafta.client.agent.config.AgentCredentialVaultService { *; }
-keep class com.zafta.client.agent.config.AgentCredentialVaultService$** { *; }
-keep class com.zafta.client.agent.config.DpapiCredentialProtector { *; }
-keep class com.zafta.client.agent.config.DpapiCredentialProtector$** { *; }
-keep class com.zafta.client.agent.config.AgentRuntimeSettingsService { *; }
-keep class com.zafta.client.agent.config.SettingsPasswordPolicy { *; }
-keep class com.zafta.client.agent.config.SettingsPasswordVaultService { *; }
-keep class com.zafta.client.agent.config.SettingsPasswordVaultService$** { *; }
-keep class com.zafta.client.agent.ui.dialogs.SettingsPasswordDialog { *; }
-keep class com.zafta.client.agent.ui.dialogs.SettingsPasswordDialog$** { *; }
-keep class com.zafta.client.agent.config.AgentErrorDecoder { *; }
-keep class com.zafta.client.agent.services.AgentTokenService { *; }
-keep class com.zafta.client.agent.system.RuntimeIntegrityGuard { *; }
-keep class com.sun.jna.** { *; }
-dontwarn com.sun.jna.**
-keep class com.zafta.client.agent.ui.AppNotifier$AuthStatus { *; }
-keep class com.zafta.client.agent.ui.AppNotifier$ConnectionStatus { *; }
-keep class com.zafta.client.agent.interfaces.** { *; }
-keep class com.zafta.client.agent.feign.** { *; }

# Keep Spring bean class names unique to prevent BeanDefinition conflicts
-keepnames @org.springframework.boot.autoconfigure.SpringBootApplication class *
-keepnames @org.springframework.context.annotation.Configuration class *
-keepnames @org.springframework.stereotype.Service class *
-keepnames @org.springframework.stereotype.Component class *

# Preserve Spring-invoked hooks & dependency injection members
-keepclassmembers class * {
    @org.springframework.context.annotation.Bean *;
    @org.springframework.beans.factory.annotation.Autowired *;
    @org.springframework.beans.factory.annotation.Value *;
    @jakarta.annotation.PostConstruct *;
    @jakarta.annotation.PreDestroy *;
    @org.springframework.context.event.EventListener *;
    @org.springframework.scheduling.annotation.Scheduled *;
    @org.springframework.scheduling.annotation.Async *;
}

# Preserve JNativeHook & constructor injection signatures
-keepclassmembers class * implements com.github.kwhat.jnativehook.keyboard.NativeKeyListener {
    *;
}
-keepclassmembers @org.springframework.stereotype.Service class * {
    public <init>(...);
}
-keepclassmembers @org.springframework.stereotype.Component class * {
    public <init>(...);
}
-keepclassmembers @org.springframework.context.annotation.Configuration class * {
    public <init>(...);
}
# Preserve Java record component fields and accessor methods
-keepclassmembers class * extends java.lang.Record {
    *;
}
