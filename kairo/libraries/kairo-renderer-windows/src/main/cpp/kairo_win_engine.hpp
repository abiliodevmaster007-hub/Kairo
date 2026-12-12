#pragma once

#include <windows.h>
#include <windowsx.h>
#include <d2d1_1.h>
#include <d3d11.h>
#include <dxgi1_2.h>
#include <dwrite.h>
#include <dwmapi.h>
#include <imm.h>
#include <wincodec.h>
#include <wrl/client.h>
#include <jni.h>

#include <cstdint>
#include <mutex>
#include <string>
#include <unordered_map>
#include <vector>

namespace kairo::win {

using Microsoft::WRL::ComPtr;

constexpr UINT WM_KAIRO_UI_SIGNAL = WM_APP + 1;

constexpr int FLAG_DISABLED = 1;
constexpr int FLAG_FOCUSED = 1 << 1;
constexpr int FLAG_PRESSED = 1 << 2;
constexpr int FLAG_ERROR = 1 << 3;
constexpr int FLAG_CHECKED = 1 << 4;
constexpr int FLAG_SELECTED = 1 << 5;
constexpr int FLAG_HOVER = 1 << 6;
constexpr int FLAG_PASSWORD = 1 << 7;
constexpr int FLAG_TEXT_NODE = 1 << 8;
constexpr int FLAG_INPUT_NODE = 1 << 9;
constexpr int FLAG_SCROLLABLE = 1 << 10;
constexpr int FLAG_CHECKBOX_NODE = 1 << 11;
constexpr int FLAG_SWITCH_NODE = 1 << 12;
constexpr int FLAG_SELECT_NODE = 1 << 13;
constexpr int FLAG_TEXT_AREA_NODE = 1 << 14;
constexpr int FLAG_PROGRESS_NODE = 1 << 15;
constexpr int FLAG_BUTTON_NODE = 1 << 16;

struct KairoSceneNode {
    int64_t id = 0;
    std::wstring componentType;
    float x = 0.0f;
    float y = 0.0f;
    float width = 0.0f;
    float height = 0.0f;
    uint32_t bgArgb = 0;
    uint32_t borderArgb = 0;
    float borderWidth = 0.0f;
    float cornerRadius = 0.0f;
    float opacity = 1.0f;
    int32_t visualFlags = 0;
    bool clipChildren = false;
    bool visible = true;
    uint32_t textArgb = 0xFFF4F4F5u;
    float fontSizePx = 14.0f;
    bool bold = false;
    std::wstring fontFamily = L"Segoe UI";
    std::wstring textAlign = L"left";
    std::wstring textContent;
    float padTop = 0.0f;
    float padRight = 0.0f;
    float padBottom = 0.0f;
    float padLeft = 0.0f;
    float progressFraction = 0.0f;
    float scrollOffsetX = 0.0f;
    float scrollOffsetY = 0.0f;
    std::vector<int64_t> childIds;
};

class KairoWinEngine {
public:
    KairoWinEngine();
    ~KairoWinEngine();

    KairoWinEngine(const KairoWinEngine&) = delete;
    KairoWinEngine& operator=(const KairoWinEngine&) = delete;

    bool initGraphics();
    bool createWindow(
        JNIEnv* env,
        const std::wstring& title,
        int widthDip,
        int heightDip,
        bool headlessOffscreen,
        jobject listener);
    bool pollEvents();
    int runEventLoop();
    void postUiSignal();
    void closeWindow();
    void setWindowTitle(const std::wstring& title);
    float dpiScale() const;

    void clearScene();
    void setRoot(int64_t rootId);
    void upsertNode(const KairoSceneNode& node);
    void setChildren(int64_t parentId, const std::vector<int64_t>& childIds);
    void setScrollOffset(int64_t nodeId, float offsetX, float offsetY);
    void setFocusedNode(int64_t nodeId, float caretX, float caretY, float caretHeight);
    void removeNode(int64_t nodeId);

    int64_t hitTest(float dipX, float dipY);
    bool measureText(
        const std::wstring& text,
        const std::wstring& fontFamily,
        float fontSizePx,
        bool bold,
        float maxWidth,
        float& outWidth,
        float& outHeight);
    bool renderFrame();
    std::vector<uint8_t> snapshotBgra(int widthPx, int heightPx);

    static std::wstring toWide(JNIEnv* env, jstring str);
    static bool setClipboardText(const std::wstring& text);
    static std::wstring getClipboardText(bool& hasText);
    static LRESULT CALLBACK wndProc(HWND hwnd, UINT msg, WPARAM wParam, LPARAM lParam);

private:
    LRESULT handleMessage(HWND hwnd, UINT msg, WPARAM wParam, LPARAM lParam);

    bool ensureSwapChainAndTarget(int widthPx, int heightPx);
    void discardDeviceResources();
    void renderScene(ID2D1RenderTarget* target, float dpiScaleVal, int viewportPxW, int viewportPxH);
    void renderNodeRecursive(
        ID2D1RenderTarget* target,
        int64_t nodeId,
        float parentAbsX,
        float parentAbsY);
    int64_t hitTestRecursive(
        int64_t nodeId,
        float dipX,
        float dipY,
        float accScrollX,
        float accScrollY,
        float parentAbsX,
        float parentAbsY) const;
    void notifyMouse(const char* methodName, const char* sig, jvalue* args);
    void notifyResize(int widthDip, int heightDip, float dpiScaleVal);
    void notifyKeyDown(int vkCode, bool shift, bool ctrl);
    void notifyCharInput(jchar ch);
    void notifyNoArg(const char* methodName);
    JNIEnv* attachCurrentThread(bool& didAttach);
    void detachIfNeeded(bool didAttach);

    mutable std::mutex mutex_;
    std::unordered_map<int64_t, KairoSceneNode> nodes_;
    int64_t rootId_ = -1;
    int64_t focusedNodeId_ = -1;
    float caretX_ = 0.0f;
    float caretY_ = 0.0f;
    float caretHeight_ = 16.0f;

    JavaVM* jvm_ = nullptr;
    jobject listenerRef_ = nullptr;
    HWND hwnd_ = nullptr;
    bool headlessOffscreen_ = false;
    bool trackingMouseLeave_ = false;
    bool closed_ = false;
    float dpiScale_ = 1.0f;
    int clientWidthPx_ = 960;
    int clientHeightPx_ = 640;

    ComPtr<ID2D1Factory1> d2dFactory_;
    ComPtr<IDWriteFactory> dwriteFactory_;
    ComPtr<IWICImagingFactory> wicFactory_;

    ComPtr<ID3D11Device> d3dDevice_;
    ComPtr<ID3D11DeviceContext> d3dContext_;
    ComPtr<ID2D1Device> d2dDevice_;
    ComPtr<ID2D1DeviceContext> d2dContext_;
    ComPtr<IDXGISwapChain1> swapChain_;
    ComPtr<ID2D1Bitmap1> targetBitmap_;
};

} // namespace kairo::win
