# libxposed API 102 入口保留与资源适配规则。
# 参考 https://github.com/libxposed/api#for-module-developers
-dontwarn io.github.libxposed.annotation.**

# 入口类必须保留无参构造函数，否则 LSPosed 无法实例化。
# 刻意不写 allowobfuscation：入口类名留在 java_init.list 里，混淆后虽然资源会被
# 同步改写（实测 R8 会改成 q0 并正确改写清单），但保留原名才能在堆栈和
# LSPosed 日志里直接认出模块，也避免清单与 dex 不同步时静默不加载。
-keep,allowoptimization public class * extends io.github.libxposed.api.XposedModule {
    public <init>();
}

# 入口清单与作用域清单可能被混淆处理，需要同步改写类名。
-adaptresourcefilecontents META-INF/xposed/java_init.list
-adaptresourcefilecontents META-INF/xposed/scope.list