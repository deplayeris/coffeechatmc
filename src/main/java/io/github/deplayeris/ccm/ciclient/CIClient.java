package io.github.deplayeris.ccm.ciclient;

import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;

import static io.github.deplayeris.ccm.coffeechatmc.LOGGER;
import static java.lang.foreign.ValueLayout.*;

/**
 * CIC核心 Client API类
 * 用于与CIC核心进行交互，通过句柄的方式能够模拟直接操控对象
 */
public class CIClient {

    /**
     * 原生库链接器实例
     */
    private static final Linker LINKER = Linker.nativeLinker();
    
    /**
     * 原生库符号查找器
     */
    private static final SymbolLookup LIBRARY_LOOKUP = loadLibrary();
    
    /**
     * 加载原生库并返回符号查找器
     * 
     * @return 符号查找器实例
     */
    private static SymbolLookup loadLibrary() {
        try {
            String osName = System.getProperty("os.name").toLowerCase();
            String libName;
            
            if (osName.contains("win")) {
                libName = "io.github.deplayeris.coffeeirc.dll";
            } else if (osName.contains("mac")) {
                libName = "io.github.deplayeris.coffeeirc.dylib";
            } else {
                libName = "io.github.deplayeris.coffeeirc.so";
            }

            String libPath = "/ciclib/" + libName;

            java.io.InputStream libStream = CIClient.class.getResourceAsStream(libPath);
            if (libStream == null) {
                throw new RuntimeException("无法找到库文件: " + libPath);
            }

            String fileExtension = osName.contains("win") ? ".dll" : (osName.contains("mac") ? ".dylib" : ".so");
            java.io.File tempLib = java.io.File.createTempFile("coffeeirc", fileExtension);
            tempLib.deleteOnExit();

            try (java.io.FileOutputStream fos = new java.io.FileOutputStream(tempLib)) {
                byte[] buffer = new byte[4096];
                int bytesRead;
                while ((bytesRead = libStream.read(buffer)) != -1) {
                    fos.write(buffer, 0, bytesRead);
                }
            }
            libStream.close();

            // 加载库
            System.load(tempLib.getAbsolutePath());
            System.out.println("[CIClient] 库文件已加载: " + tempLib.getAbsolutePath());
            
            // 使用 loaderLookup 获取符号
            SymbolLookup loaderLookup = SymbolLookup.loaderLookup();
            
            // 测试是否能找到符号
            var testSymbol = loaderLookup.find("CreateClient@@V1.0");
            if (testSymbol.isPresent()) {
                System.out.println("[CIClient] ✓ loaderLookup 能找到 CreateClient@@V1.0");
            } else {
                System.err.println("[CIClient] ✗ loaderLookup 也找不到符号");
            }
            
            return loaderLookup;
        } catch (Exception e) {
            LOGGER.error("[CIClient] 加载原生库失败: " + e.getMessage());
            e.printStackTrace();
            throw new RuntimeException("无法加载 CoffeeIRC 原生库", e);
        }
    }
    
    /**
     * CreateClient 函数句柄
     */
    private static final MethodHandle CREATE_CLIENT_HANDLE;
    
    /**
     * StartClient 函数句柄
     */
    private static final MethodHandle START_CLIENT_HANDLE;
    
    /**
     * DestroyClient 函数句柄
     */
    private static final MethodHandle DESTROY_CLIENT_HANDLE;
    
    /**
     * SendMessage 函数句柄
     */
    private static final MethodHandle SEND_MESSAGE_HANDLE;
    
    /**
     * Disconnect 函数句柄
     */
    private static final MethodHandle DISCONNECT_HANDLE;
    
    /**
     * IsConnected 函数句柄
     */
    private static final MethodHandle IS_CONNECTED_HANDLE;
    
    static {
        try {
            LOGGER.info("[CIClient] 开始初始化 FFM 函数句柄...");
            
            java.util.List<String> requiredSymbols = java.util.List.of(
                "CreateClient", "StartClient", "DestroyClient", 
                "SendMessage", "Disconnect", "IsConnected"
            );
            
            for (String symbol : requiredSymbols) {
                var found = LIBRARY_LOOKUP.find(symbol);
                if (found.isPresent()) {
                    LOGGER.info("[CIClient] ✓ 找到符号: " + symbol);
                } else {
                    LOGGER.error("[CIClient] ✗ 未找到符号: " + symbol);
                    // 尝试带版本后缀的符号
                    var foundVersioned = LIBRARY_LOOKUP.find(symbol + "@@V1.0");
                    if (foundVersioned.isPresent()) {
                        LOGGER.info("[CIClient]   └─ 但找到版本化符号: " + symbol + "@@V1.0");
                    }
                }
            }
            
            java.util.function.Function<String, MemorySegment> findSymbol = (name) -> {
                var result = LIBRARY_LOOKUP.find(name);
                if (result.isPresent()) {
                    return result.get();
                }
                result = LIBRARY_LOOKUP.find(name + "@@V1.0");
                if (result.isPresent()) {
                    return result.get();
                }
                throw new RuntimeException("找不到符号: " + name + " 或 " + name + "@@V1.0");
            };
            
            // CreateClient: (int, string, int, string, string, string, string, string) -> pointer
            FunctionDescriptor createClientDesc = FunctionDescriptor.of(
                ADDRESS,
                JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS
            );
            CREATE_CLIENT_HANDLE = LINKER.downcallHandle(
                findSymbol.apply("CreateClient"),
                createClientDesc
            );
            
            // StartClient: (pointer) -> void
            FunctionDescriptor startClientDesc = FunctionDescriptor.ofVoid(ADDRESS);
            START_CLIENT_HANDLE = LINKER.downcallHandle(
                findSymbol.apply("StartClient"),
                startClientDesc
            );
            
            // DestroyClient: (pointer) -> void
            FunctionDescriptor destroyClientDesc = FunctionDescriptor.ofVoid(ADDRESS);
            DESTROY_CLIENT_HANDLE = LINKER.downcallHandle(
                findSymbol.apply("DestroyClient"),
                destroyClientDesc
            );
            
            // SendMessage: (pointer, string) -> void
            FunctionDescriptor sendMessageDesc = FunctionDescriptor.ofVoid(ADDRESS, ADDRESS);
            SEND_MESSAGE_HANDLE = LINKER.downcallHandle(
                findSymbol.apply("SendMessage"),
                sendMessageDesc
            );
            
            // Disconnect: (pointer) -> void
            FunctionDescriptor disconnectDesc = FunctionDescriptor.ofVoid(ADDRESS);
            DISCONNECT_HANDLE = LINKER.downcallHandle(
                findSymbol.apply("Disconnect"),
                disconnectDesc
            );
            
            // IsConnected: (pointer) -> int
            FunctionDescriptor isConnectedDesc = FunctionDescriptor.of(JAVA_INT, ADDRESS);
            IS_CONNECTED_HANDLE = LINKER.downcallHandle(
                findSymbol.apply("IsConnected"),
                isConnectedDesc
            );
            
            LOGGER.info("[CIClient] FFM 函数句柄初始化成功");
        } catch (Exception e) {
            LOGGER.error("[CIClient] 初始化函数句柄失败: " + e.getMessage());
            e.printStackTrace();
            throw new RuntimeException("无法初始化 FFM 函数句柄", e);
        }
    }
    
    /**
     * 客户端句柄 (MemorySegment)
     */
    private MemorySegment clientHandle = null;
    
    /**
     * 是否已初始化标志
     */
    private boolean isInitialized = false;
    
    /**
     * 内存分配器
     */
    private final Arena arena = Arena.ofAuto();
    
    /**
     * 一个工具方法。将 Java String 转换为原生 C 字符串 (UTF-8)
     * @param str Java 字符串
     * @return 原生内存段
     */
    private MemorySegment ToCString(String str) {
        if (str == null) {
            return MemorySegment.NULL;
        }
        byte[] bytes = str.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        MemorySegment segment = arena.allocate(bytes.length + 1);
        segment.copyFrom(MemorySegment.ofArray(bytes));
        segment.set(JAVA_BYTE, bytes.length, (byte) 0); //这里用于添加null终止符
        return segment;
    }
    
    /**
     * 初始化并创建客户端实例
     * 
     * @param ipProtocol IP协议版本 (4 或 6)
     *                   4 表示 IPv4, 6 表示 IPv6
     * @param ip 服务器IP地址
     * @param port 服务器端口
     * @param nickname 用户昵称
     * @param username 用户名
     * @param distName 发行版名称
     * @param customKey 自定义密钥
     * @param sIFP Show信息文件路径(可选,传 ".show")
     */
    public void initialize(int ipProtocol, String ip, int port, String nickname, String username, String distName, String customKey, String sIFP) {
        if (isInitialized) {
            LOGGER.info("[CIClient] 客户端已经初始化");
            return;
        }
        
        try {
            MemorySegment ipSeg = ToCString(ip);
            MemorySegment nicknameSeg = ToCString(nickname);
            MemorySegment usernameSeg = ToCString(username);
            MemorySegment distNameSeg = ToCString(distName);
            MemorySegment customKeySeg = ToCString(customKey != null ? customKey : "");
            MemorySegment sIFPSeg = ToCString(sIFP != null ? sIFP : ".show");

            clientHandle = (MemorySegment) CREATE_CLIENT_HANDLE.invokeExact(
                ipProtocol,
                ipSeg,
                port,
                nicknameSeg,
                usernameSeg,
                distNameSeg,
                customKeySeg,
                sIFPSeg
            );
            
            if (clientHandle != null && !clientHandle.equals(MemorySegment.NULL)) {
                isInitialized = true;
                LOGGER.info("[CIClient] 客户端实例创建成功");
            } else {
                LOGGER.error("[CIClient] 客户端实例创建失败");
            }
        } catch (Throwable e) {
            LOGGER.error("[CIClient] 初始化失败: " + e.getMessage());
            e.printStackTrace();
        }
    }
    
    /**
     * 启动客户端
     */
    public void start() {
        if (!isInitialized || clientHandle == null) {
            LOGGER.error("[CIClient] 客户端未初始化,无法启动");
            return;
        }
        
        try {
            START_CLIENT_HANDLE.invokeExact(clientHandle);
            LOGGER.info("[CIClient] 客户端已启动");
        } catch (Throwable e) {
            LOGGER.error("[CIClient] 启动失败: " + e.getMessage());
            e.printStackTrace();
        }
    }
    
    /**
     * 发送消息
     * 
     * @param message 要发送的消息内容
     */
    public void sendMessage(String message) {
        if (!isInitialized || clientHandle == null) {
            LOGGER.error("[CIClient] 客户端未初始化,无法发送消息");
            return;
        }
        
        if (message == null) {
            LOGGER.error("[CIClient] 消息内容不能为空");
            return;
        }
        
        try {
            MemorySegment messageSeg = ToCString(message);
            SEND_MESSAGE_HANDLE.invokeExact(clientHandle, messageSeg);
        } catch (Throwable e) {
            LOGGER.error("[CIClient] 发送消息失败: " + e.getMessage());
            e.printStackTrace();
        }
    }
    
    /**
     * 断开连接
     */
    public void disconnect() {
        if (!isInitialized || clientHandle == null) {
            LOGGER.error("[CIClient] 客户端未初始化,无法断开连接");
            return;
        }
        
        try {
            DISCONNECT_HANDLE.invokeExact(clientHandle);
            LOGGER.info("[CIClient] 已断开连接");
        } catch (Throwable e) {
            LOGGER.error("[CIClient] 断开连接失败: " + e.getMessage());
            e.printStackTrace();
        }
    }
    
    /**
     * 检查是否已连接
     * 
     * @return true 表示已连接, false 表示未连接
     */
    public boolean isConnected() {
        if (!isInitialized || clientHandle == null) {
            return false;
        }
        
        try {
            int status = (int) IS_CONNECTED_HANDLE.invokeExact(clientHandle);
            return status == 1;
        } catch (Throwable e) {
            LOGGER.error("[CIClient] 检查连接状态失败: " + e.getMessage());
            return false;
        }
    }
    
    /**
     * 销毁客户端,释放资源
     */
    public void destroy() {
        if (!isInitialized || clientHandle == null) {
            LOGGER.error("[CIClient] 客户端未初始化,无需销毁");
            return;
        }
        
        try {
            DESTROY_CLIENT_HANDLE.invokeExact(clientHandle);
            clientHandle = null;
            isInitialized = false;
            LOGGER.info("[CIClient] 客户端已销毁");
        } catch (Throwable e) {
            LOGGER.error("[CIClient] 销毁失败: " + e.getMessage());
            e.printStackTrace();
        }
    }
    
    /**
     * 获取客户端句柄
     * 
     * @return 客户端句柄 (MemorySegment)
     */
    public MemorySegment getClientHandle() {
        return clientHandle;
    }
    
    /**
     * 检查是否已初始化
     * 
     * @return true 表示已初始化
     */
    public boolean isInitialized() {
        return isInitialized;
    }
}
