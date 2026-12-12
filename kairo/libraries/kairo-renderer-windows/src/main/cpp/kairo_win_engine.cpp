#include "kairo_win_engine.hpp"

#include <algorithm>
#include <cmath>
#include <cstring>

#ifndef DWMWA_USE_IMMERSIVE_DARK_MODE
#define DWMWA_USE_IMMERSIVE_DARK_MODE 20
#endif

namespace kairo::win {

namespace {

constexpr wchar_t KAIRO_WINDOW_CLASS[] = L"KairoNativeDirect2DWindow";

inline D2D1_COLOR_F argbToColorF(uint32_t argb) {
    const float a = static_cast<float>((argb >> 24) & 0xFFu) / 255.0f;
    const float r = static_cast<float>((argb >> 16) & 0xFFu) / 255.0f;
    const float g = static_cast<float>((argb >> 8) & 0xFFu) / 255.0f;
    const float b = static_cast<float>(argb & 0xFFu) / 255.0f;
    return D2D1::ColorF(r, g, b, a);
}

inline bool hasVisibleAlpha(uint32_t argb) {
    return ((argb >> 24) & 0xFFu) != 0u;
}

void registerWindowClassOnce(HINSTANCE instance) {
    static std::once_flag flag;
    std::call_once(flag, [instance]() {
        WNDCLASSEXW wc{};
        wc.cbSize = sizeof(wc);
        wc.style = CS_HREDRAW | CS_VREDRAW;
        wc.lpfnWndProc = &KairoWinEngine::wndProc;
        wc.hInstance = instance;
        wc.hCursor = LoadCursorW(nullptr, IDC_ARROW);
        wc.hbrBackground = nullptr;
        wc.lpszClassName = KAIRO_WINDOW_CLASS;
        RegisterClassExW(&wc);
    });
}

float queryWindowDpiScale(HWND hwnd) {
    UINT dpi = 96;
    if (hwnd != nullptr) {
        HMODULE user32 = GetModuleHandleW(L"user32.dll");
        if (user32 != nullptr) {
            using GetDpiForWindowFn = UINT(WINAPI*)(HWND);
            auto fn = reinterpret_cast<GetDpiForWindowFn>(
                GetProcAddress(user32, "GetDpiForWindow"));
            if (fn != nullptr) {
                UINT v = fn(hwnd);
                if (v >= 96) {
                    dpi = v;
                }
            }
        }
    }
    return static_cast<float>(dpi) / 96.0f;
}

void enablePerMonitorDpiAwarenessOnce() {
    static std::once_flag dpiFlag;
    std::call_once(dpiFlag, []() {
        HMODULE user32 = GetModuleHandleW(L"user32.dll");
        if (user32 != nullptr) {
            using SetProcessDpiAwarenessContextFn = BOOL(WINAPI*)(HANDLE);
            auto fn = reinterpret_cast<SetProcessDpiAwarenessContextFn>(
                GetProcAddress(user32, "SetProcessDpiAwarenessContext"));
            if (fn != nullptr) {
                fn(reinterpret_cast<HANDLE>(-4)); // DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2
            }
        }
    });
}

} // namespace

KairoWinEngine::KairoWinEngine() {
    HRESULT coHr = CoInitializeEx(nullptr, COINIT_MULTITHREADED);
    (void)coHr;
    initGraphics();
}

KairoWinEngine::~KairoWinEngine() {
    if (hwnd_ != nullptr) {
        HWND h = hwnd_;
        hwnd_ = nullptr;
        SetWindowLongPtrW(h, GWLP_USERDATA, 0);
        DestroyWindow(h);
    }
    discardDeviceResources();
    if (listenerRef_ != nullptr && jvm_ != nullptr) {
        bool attached = false;
        JNIEnv* env = attachCurrentThread(attached);
        if (env != nullptr) {
            env->DeleteGlobalRef(listenerRef_);
            detachIfNeeded(attached);
        }
        listenerRef_ = nullptr;
    }
}

bool KairoWinEngine::initGraphics() {
    if (!d2dFactory_) {
        D2D1_FACTORY_OPTIONS options{};
        HRESULT hr = D2D1CreateFactory(
            D2D1_FACTORY_TYPE_MULTI_THREADED,
            __uuidof(ID2D1Factory1),
            &options,
            reinterpret_cast<void**>(d2dFactory_.GetAddressOf()));
        if (FAILED(hr)) {
            return false;
        }
    }
    if (!dwriteFactory_) {
        HRESULT hr = DWriteCreateFactory(
            DWRITE_FACTORY_TYPE_SHARED,
            __uuidof(IDWriteFactory),
            reinterpret_cast<IUnknown**>(dwriteFactory_.GetAddressOf()));
        if (FAILED(hr)) {
            return false;
        }
    }
    if (!wicFactory_) {
        HRESULT hr = CoCreateInstance(
            CLSID_WICImagingFactory,
            nullptr,
            CLSCTX_INPROC_SERVER,
            IID_PPV_ARGS(wicFactory_.GetAddressOf()));
        if (FAILED(hr)) {
            wicFactory_.Reset();
        }
    }
    return true;
}

bool KairoWinEngine::createWindow(
    JNIEnv* env,
    const std::wstring& title,
    int widthDip,
    int heightDip,
    bool headlessOffscreen,
    jobject listener) {
    if (!initGraphics()) {
        return false;
    }

    enablePerMonitorDpiAwarenessOnce();
    HINSTANCE instance = GetModuleHandleW(nullptr);
    registerWindowClassOnce(instance);

    if (env != nullptr) {
        env->GetJavaVM(&jvm_);
        if (listenerRef_ != nullptr) {
            env->DeleteGlobalRef(listenerRef_);
            listenerRef_ = nullptr;
        }
        if (listener != nullptr) {
            listenerRef_ = env->NewGlobalRef(listener);
        }
    }

    headlessOffscreen_ = headlessOffscreen;
    closed_ = false;
    clientWidthPx_ = std::max(160, widthDip);
    clientHeightPx_ = std::max(120, heightDip);

    DWORD style = headlessOffscreen ? WS_POPUP : WS_OVERLAPPEDWINDOW;
    RECT rc{0, 0, clientWidthPx_, clientHeightPx_};
    AdjustWindowRectEx(&rc, style, FALSE, 0);

    HWND created = CreateWindowExW(
        0,
        KAIRO_WINDOW_CLASS,
        title.c_str(),
        style,
        CW_USEDEFAULT,
        CW_USEDEFAULT,
        rc.right - rc.left,
        rc.bottom - rc.top,
        nullptr,
        nullptr,
        instance,
        this);

    if (created == nullptr) {
        return false;
    }

    hwnd_ = created;
    dpiScale_ = queryWindowDpiScale(hwnd_);

    BOOL darkTitle = TRUE;
    DwmSetWindowAttribute(hwnd_, DWMWA_USE_IMMERSIVE_DARK_MODE, &darkTitle, sizeof(darkTitle));

    if (!headlessOffscreen_) {
        int scaledW = static_cast<int>(std::lround(static_cast<float>(widthDip) * dpiScale_));
        int scaledH = static_cast<int>(std::lround(static_cast<float>(heightDip) * dpiScale_));
        RECT scaledRc{0, 0, scaledW, scaledH};
        AdjustWindowRectEx(&scaledRc, style, FALSE, 0);
        SetWindowPos(
            hwnd_,
            nullptr,
            0,
            0,
            scaledRc.right - scaledRc.left,
            scaledRc.bottom - scaledRc.top,
            SWP_NOMOVE | SWP_NOZORDER | SWP_NOACTIVATE);
        ShowWindow(hwnd_, SW_SHOW);
        UpdateWindow(hwnd_);
    }

    RECT client{};
    if (GetClientRect(hwnd_, &client)) {
        clientWidthPx_ = std::max(1, static_cast<int>(client.right - client.left));
        clientHeightPx_ = std::max(1, static_cast<int>(client.bottom - client.top));
    }
    return true;
}

bool KairoWinEngine::pollEvents() {
    if (closed_) {
        return false;
    }
    MSG msg{};
    while (PeekMessageW(&msg, nullptr, 0, 0, PM_REMOVE)) {
        if (msg.message == WM_QUIT) {
            closed_ = true;
            return false;
        }
        TranslateMessage(&msg);
        DispatchMessageW(&msg);
    }
    return !closed_;
}

int KairoWinEngine::runEventLoop() {
    MSG msg{};
    while (GetMessageW(&msg, nullptr, 0, 0) > 0) {
        TranslateMessage(&msg);
        DispatchMessageW(&msg);
    }
    closed_ = true;
    return static_cast<int>(msg.wParam);
}

void KairoWinEngine::postUiSignal() {
    if (hwnd_ != nullptr && !closed_) {
        PostMessageW(hwnd_, WM_KAIRO_UI_SIGNAL, 0, 0);
    }
}

void KairoWinEngine::closeWindow() {
    if (hwnd_ != nullptr && !closed_) {
        PostMessageW(hwnd_, WM_CLOSE, 0, 0);
    }
}

void KairoWinEngine::setWindowTitle(const std::wstring& title) {
    if (hwnd_ != nullptr) {
        SetWindowTextW(hwnd_, title.c_str());
    }
}

float KairoWinEngine::dpiScale() const {
    return dpiScale_;
}

void KairoWinEngine::clearScene() {
    std::lock_guard<std::mutex> lock(mutex_);
    nodes_.clear();
    rootId_ = -1;
    focusedNodeId_ = -1;
}

void KairoWinEngine::setRoot(int64_t rootId) {
    std::lock_guard<std::mutex> lock(mutex_);
    rootId_ = rootId;
}

void KairoWinEngine::upsertNode(const KairoSceneNode& incoming) {
    std::lock_guard<std::mutex> lock(mutex_);
    auto it = nodes_.find(incoming.id);
    if (it == nodes_.end()) {
        nodes_.emplace(incoming.id, incoming);
    } else {
        auto preservedChildren = std::move(it->second.childIds);
        float sx = it->second.scrollOffsetX;
        float sy = it->second.scrollOffsetY;
        it->second = incoming;
        it->second.childIds = std::move(preservedChildren);
        it->second.scrollOffsetX = sx;
        it->second.scrollOffsetY = sy;
    }
}

void KairoWinEngine::setChildren(int64_t parentId, const std::vector<int64_t>& childIds) {
    std::lock_guard<std::mutex> lock(mutex_);
    auto it = nodes_.find(parentId);
    if (it != nodes_.end()) {
        it->second.childIds = childIds;
    }
}

void KairoWinEngine::setScrollOffset(int64_t nodeId, float offsetX, float offsetY) {
    std::lock_guard<std::mutex> lock(mutex_);
    auto it = nodes_.find(nodeId);
    if (it != nodes_.end()) {
        it->second.scrollOffsetX = offsetX;
        it->second.scrollOffsetY = offsetY;
    }
}

void KairoWinEngine::setFocusedNode(int64_t nodeId, float caretX, float caretY, float caretHeight) {
    {
        std::lock_guard<std::mutex> lock(mutex_);
        focusedNodeId_ = nodeId;
        caretX_ = caretX;
        caretY_ = caretY;
        caretHeight_ = caretHeight;
    }
    if (hwnd_ != nullptr && nodeId >= 0) {
        HIMC imc = ImmGetContext(hwnd_);
        if (imc != nullptr) {
            COMPOSITIONFORM cf{};
            cf.dwStyle = CFS_POINT;
            cf.ptCurrentPos.x = static_cast<LONG>(std::lround(caretX * dpiScale_));
            cf.ptCurrentPos.y = static_cast<LONG>(std::lround((caretY + caretHeight) * dpiScale_));
            ImmSetCompositionWindow(imc, &cf);
            ImmReleaseContext(hwnd_, imc);
        }
    }
}

void KairoWinEngine::removeNode(int64_t nodeId) {
    std::lock_guard<std::mutex> lock(mutex_);
    auto it = nodes_.find(nodeId);
    if (it == nodes_.end()) {
        return;
    }
    std::vector<int64_t> stack{nodeId};
    while (!stack.empty()) {
        int64_t cur = stack.back();
        stack.pop_back();
        auto curIt = nodes_.find(cur);
        if (curIt != nodes_.end()) {
            for (int64_t c : curIt->second.childIds) {
                stack.push_back(c);
            }
            nodes_.erase(curIt);
        }
    }
    if (rootId_ == nodeId) {
        rootId_ = -1;
    }
    if (focusedNodeId_ == nodeId) {
        focusedNodeId_ = -1;
    }
}

int64_t KairoWinEngine::hitTest(float dipX, float dipY) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (rootId_ < 0) {
        return -1;
    }
    return hitTestRecursive(rootId_, dipX, dipY, 0.0f, 0.0f, 0.0f, 0.0f);
}

int64_t KairoWinEngine::hitTestRecursive(
    int64_t nodeId,
    float dipX,
    float dipY,
    float accScrollX,
    float accScrollY,
    float parentAbsX,
    float parentAbsY) const {
    auto it = nodes_.find(nodeId);
    if (it == nodes_.end()) {
        return -1;
    }
    const KairoSceneNode& node = it->second;
    if (!node.visible || node.width <= 0.0f || node.height <= 0.0f) {
        return -1;
    }
    float absX = parentAbsX + node.x;
    float absY = parentAbsY + node.y;
    float left = absX - accScrollX;
    float top = absY - accScrollY;
    float right = left + node.width;
    float bottom = top + node.height;
    if (dipX < left || dipX > right || dipY < top || dipY > bottom) {
        return -1;
    }
    float nextScrollX = accScrollX + node.scrollOffsetX;
    float nextScrollY = accScrollY + node.scrollOffsetY;
    for (auto rit = node.childIds.rbegin(); rit != node.childIds.rend(); ++rit) {
        int64_t hit = hitTestRecursive(*rit, dipX, dipY, nextScrollX, nextScrollY, absX, absY);
        if (hit >= 0) {
            return hit;
        }
    }
    return node.id;
}

bool KairoWinEngine::measureText(
    const std::wstring& text,
    const std::wstring& fontFamily,
    float fontSizePx,
    bool bold,
    float maxWidth,
    float& outWidth,
    float& outHeight) {
    if (!initGraphics() || !dwriteFactory_) {
        return false;
    }
    const std::wstring family = fontFamily.empty() ? L"Segoe UI" : fontFamily;
    ComPtr<IDWriteTextFormat> textFormat;
    HRESULT hr = dwriteFactory_->CreateTextFormat(
        family.c_str(),
        nullptr,
        bold ? DWRITE_FONT_WEIGHT_SEMI_BOLD : DWRITE_FONT_WEIGHT_NORMAL,
        DWRITE_FONT_STYLE_NORMAL,
        DWRITE_FONT_STRETCH_NORMAL,
        std::max(8.0f, fontSizePx),
        L"",
        textFormat.GetAddressOf());
    if (FAILED(hr) || !textFormat) {
        return false;
    }
    float constraintW = (std::isfinite(maxWidth) && maxWidth > 0.0f) ? maxWidth : 1000000.0f;
    ComPtr<IDWriteTextLayout> layout;
    hr = dwriteFactory_->CreateTextLayout(
        text.c_str(),
        static_cast<UINT32>(text.size()),
        textFormat.Get(),
        constraintW,
        1000000.0f,
        layout.GetAddressOf());
    if (FAILED(hr) || !layout) {
        return false;
    }
    DWRITE_TEXT_METRICS metrics{};
    if (FAILED(layout->GetMetrics(&metrics))) {
        return false;
    }
    outWidth = std::ceil(metrics.widthIncludingTrailingWhitespace);
    outHeight = std::ceil(metrics.height);
    return true;
}

bool KairoWinEngine::ensureSwapChainAndTarget(int widthPx, int heightPx) {
    if (hwnd_ == nullptr || widthPx <= 0 || heightPx <= 0 || !d2dFactory_) {
        return false;
    }

    if (!d3dDevice_) {
        UINT creationFlags = D3D11_CREATE_DEVICE_BGRA_SUPPORT;
        D3D_FEATURE_LEVEL featureLevels[] = {
            D3D_FEATURE_LEVEL_11_1,
            D3D_FEATURE_LEVEL_11_0,
            D3D_FEATURE_LEVEL_10_1,
            D3D_FEATURE_LEVEL_10_0
        };
        HRESULT hr = D3D11CreateDevice(
            nullptr,
            D3D_DRIVER_TYPE_HARDWARE,
            nullptr,
            creationFlags,
            featureLevels,
            ARRAYSIZE(featureLevels),
            D3D11_SDK_VERSION,
            d3dDevice_.GetAddressOf(),
            nullptr,
            d3dContext_.GetAddressOf());
        if (FAILED(hr)) {
            hr = D3D11CreateDevice(
                nullptr,
                D3D_DRIVER_TYPE_WARP,
                nullptr,
                creationFlags,
                featureLevels,
                ARRAYSIZE(featureLevels),
                D3D11_SDK_VERSION,
                d3dDevice_.GetAddressOf(),
                nullptr,
                d3dContext_.GetAddressOf());
        }
        if (FAILED(hr)) {
            return false;
        }
    }

    if (!d2dDevice_) {
        ComPtr<IDXGIDevice> dxgiDevice;
        if (FAILED(d3dDevice_.As(&dxgiDevice))) {
            return false;
        }
        if (FAILED(d2dFactory_->CreateDevice(dxgiDevice.Get(), d2dDevice_.GetAddressOf()))) {
            return false;
        }
        if (FAILED(d2dDevice_->CreateDeviceContext(
                D2D1_DEVICE_CONTEXT_OPTIONS_NONE,
                d2dContext_.GetAddressOf()))) {
            return false;
        }
    }

    if (!swapChain_) {
        ComPtr<IDXGIDevice> dxgiDevice;
        ComPtr<IDXGIAdapter> dxgiAdapter;
        ComPtr<IDXGIFactory2> dxgiFactory;
        if (FAILED(d3dDevice_.As(&dxgiDevice))
            || FAILED(dxgiDevice->GetAdapter(dxgiAdapter.GetAddressOf()))
            || FAILED(dxgiAdapter->GetParent(IID_PPV_ARGS(dxgiFactory.GetAddressOf())))) {
            return false;
        }

        DXGI_SWAP_CHAIN_DESC1 desc{};
        desc.Width = static_cast<UINT>(widthPx);
        desc.Height = static_cast<UINT>(heightPx);
        desc.Format = DXGI_FORMAT_B8G8R8A8_UNORM;
        desc.Stereo = FALSE;
        desc.SampleDesc.Count = 1;
        desc.SampleDesc.Quality = 0;
        desc.BufferUsage = DXGI_USAGE_RENDER_TARGET_OUTPUT;
        desc.BufferCount = 2;
        desc.Scaling = DXGI_SCALING_STRETCH;
        desc.SwapEffect = DXGI_SWAP_EFFECT_FLIP_SEQUENTIAL;
        desc.AlphaMode = DXGI_ALPHA_MODE_IGNORE;

        HRESULT hr = dxgiFactory->CreateSwapChainForHwnd(
            d3dDevice_.Get(),
            hwnd_,
            &desc,
            nullptr,
            nullptr,
            swapChain_.GetAddressOf());
        if (FAILED(hr)) {
            return false;
        }
    } else if (!targetBitmap_) {
        // Resize swap chain buffers when targetBitmap_ was cleared on WM_SIZE.
        if (d2dContext_) {
            d2dContext_->SetTarget(nullptr);
        }
        HRESULT hr = swapChain_->ResizeBuffers(
            2,
            static_cast<UINT>(widthPx),
            static_cast<UINT>(heightPx),
            DXGI_FORMAT_B8G8R8A8_UNORM,
            0);
        if (FAILED(hr)) {
            discardDeviceResources();
            return false;
        }
    }

    if (!targetBitmap_) {
        ComPtr<IDXGISurface> dxgiBackBuffer;
        if (FAILED(swapChain_->GetBuffer(0, IID_PPV_ARGS(dxgiBackBuffer.GetAddressOf())))) {
            return false;
        }
        D2D1_BITMAP_PROPERTIES1 props = D2D1::BitmapProperties1(
            D2D1_BITMAP_OPTIONS_TARGET | D2D1_BITMAP_OPTIONS_CANNOT_DRAW,
            D2D1::PixelFormat(DXGI_FORMAT_B8G8R8A8_UNORM, D2D1_ALPHA_MODE_PREMULTIPLIED),
            96.0f * dpiScale_,
            96.0f * dpiScale_);
        if (FAILED(d2dContext_->CreateBitmapFromDxgiSurface(
                dxgiBackBuffer.Get(),
                &props,
                targetBitmap_.GetAddressOf()))) {
            return false;
        }
        d2dContext_->SetTarget(targetBitmap_.Get());
    }
    return true;
}

void KairoWinEngine::discardDeviceResources() {
    if (d2dContext_) {
        d2dContext_->SetTarget(nullptr);
    }
    targetBitmap_.Reset();
    swapChain_.Reset();
    d2dContext_.Reset();
    d2dDevice_.Reset();
    d3dContext_.Reset();
    d3dDevice_.Reset();
}

bool KairoWinEngine::renderFrame() {
    if (hwnd_ == nullptr || headlessOffscreen_) {
        return false;
    }
    if (!ensureSwapChainAndTarget(clientWidthPx_, clientHeightPx_)) {
        return false;
    }
    renderScene(d2dContext_.Get(), dpiScale_, clientWidthPx_, clientHeightPx_);
    HRESULT hr = swapChain_->Present(1, 0);
    if (hr == DXGI_ERROR_DEVICE_REMOVED || hr == DXGI_ERROR_DEVICE_RESET) {
        discardDeviceResources();
        return false;
    }
    return SUCCEEDED(hr);
}

std::vector<uint8_t> KairoWinEngine::snapshotBgra(int widthPx, int heightPx) {
    if (widthPx <= 0 || heightPx <= 0 || !initGraphics() || !wicFactory_ || !d2dFactory_) {
        return {};
    }
    ComPtr<IWICBitmap> wicBitmap;
    HRESULT hr = wicFactory_->CreateBitmap(
        static_cast<UINT>(widthPx),
        static_cast<UINT>(heightPx),
        GUID_WICPixelFormat32bppPBGRA,
        WICBitmapCacheOnLoad,
        wicBitmap.GetAddressOf());
    if (FAILED(hr) || !wicBitmap) {
        return {};
    }
    D2D1_RENDER_TARGET_PROPERTIES rtProps = D2D1::RenderTargetProperties(
        D2D1_RENDER_TARGET_TYPE_DEFAULT,
        D2D1::PixelFormat(DXGI_FORMAT_B8G8R8A8_UNORM, D2D1_ALPHA_MODE_PREMULTIPLIED),
        96.0f,
        96.0f);
    ComPtr<ID2D1RenderTarget> renderTarget;
    hr = d2dFactory_->CreateWicBitmapRenderTarget(
        wicBitmap.Get(),
        rtProps,
        renderTarget.GetAddressOf());
    if (FAILED(hr) || !renderTarget) {
        return {};
    }

    renderScene(renderTarget.Get(), 1.0f, widthPx, heightPx);

    const UINT stride = static_cast<UINT>(widthPx * 4);
    std::vector<uint8_t> pixels(static_cast<size_t>(stride) * static_cast<size_t>(heightPx));
    WICRect lockRect{0, 0, widthPx, heightPx};
    hr = wicBitmap->CopyPixels(&lockRect, stride, static_cast<UINT>(pixels.size()), pixels.data());
    if (FAILED(hr)) {
        return {};
    }
    return pixels;
}

void KairoWinEngine::renderScene(
    ID2D1RenderTarget* target,
    float dpiScaleVal,
    int viewportPxW,
    int viewportPxH) {
    if (target == nullptr) {
        return;
    }
    (void)viewportPxW;
    (void)viewportPxH;
    std::lock_guard<std::mutex> lock(mutex_);
    target->BeginDraw();
    target->SetDpi(96.0f * dpiScaleVal, 96.0f * dpiScaleVal);
    target->SetTransform(D2D1::Matrix3x2F::Identity());
    target->Clear(argbToColorF(0xFF09090Bu));
    if (rootId_ >= 0) {
        renderNodeRecursive(target, rootId_, 0.0f, 0.0f);
    }
    target->EndDraw();
}

void KairoWinEngine::renderNodeRecursive(
    ID2D1RenderTarget* target,
    int64_t nodeId,
    float parentAbsX,
    float parentAbsY) {
    auto it = nodes_.find(nodeId);
    if (it == nodes_.end()) {
        return;
    }
    const KairoSceneNode& node = it->second;
    if (!node.visible || node.opacity <= 0.01f) {
        return;
    }

    const float absX = parentAbsX + node.x;
    const float absY = parentAbsY + node.y;
    const D2D1_RECT_F rect = D2D1::RectF(absX, absY, absX + node.width, absY + node.height);
    const bool hasBounds = node.width > 0.0f && node.height > 0.0f;

    ComPtr<ID2D1Layer> opacityLayer;
    bool pushedOpacityLayer = false;
    if (node.opacity < 0.995f && hasBounds) {
        if (SUCCEEDED(target->CreateLayer(&opacityLayer))) {
            target->PushLayer(
                D2D1::LayerParameters(rect, nullptr, D2D1_ANTIALIAS_MODE_PER_PRIMITIVE,
                    D2D1::Matrix3x2F::Identity(), node.opacity),
                opacityLayer.Get());
            pushedOpacityLayer = true;
        }
    }

    if (hasBounds) {
        const float effRadius = std::min(node.cornerRadius, std::min(node.width, node.height) * 0.5f);
        if ((node.visualFlags & FLAG_CHECKBOX_NODE) != 0) {
            const float boxSize = 18.0f;
            const float leftPad = node.borderWidth + std::max(0.0f, node.padLeft);
            const float rightPad = node.borderWidth + std::max(0.0f, node.padRight);
            const float boxX = rect.left + leftPad;
            const float boxY = rect.top + std::max(0.0f, (rect.bottom - rect.top) - boxSize) * 0.5f;
            const D2D1_RECT_F boxRect = D2D1::RectF(boxX, boxY, boxX + boxSize, boxY + boxSize);
            const bool isChecked = (node.visualFlags & FLAG_CHECKED) != 0;
            const bool isHover = (node.visualFlags & FLAG_HOVER) != 0;
            const bool isDisabled = (node.visualFlags & FLAG_DISABLED) != 0;

            uint32_t boxBg = isChecked
                ? (isDisabled ? 0x804F46E5u : (isHover ? 0xFF4338CAu : 0xFF4F46E5u))
                : (isHover ? 0xFF27272Au : 0xFF18181Bu);
            ComPtr<ID2D1SolidColorBrush> boxBrush;
            if (SUCCEEDED(target->CreateSolidColorBrush(argbToColorF(boxBg), boxBrush.GetAddressOf()))) {
                target->FillRoundedRectangle(D2D1::RoundedRect(boxRect, 3.5f, 3.5f), boxBrush.Get());
            }

            uint32_t borderCol = isChecked
                ? (isDisabled ? 0x804F46E5u : 0xFF6366F1u)
                : (isHover ? 0xFFA1A1AAu : 0xFF52525Bu);
            ComPtr<ID2D1SolidColorBrush> strokeBrush;
            if (SUCCEEDED(target->CreateSolidColorBrush(argbToColorF(borderCol), strokeBrush.GetAddressOf()))) {
                target->DrawRoundedRectangle(D2D1::RoundedRect(boxRect, 3.5f, 3.5f), strokeBrush.Get(), 1.5f);
            }

            if (isChecked) {
                ComPtr<ID2D1SolidColorBrush> checkBrush;
                if (SUCCEEDED(target->CreateSolidColorBrush(argbToColorF(0xFFFFFFFFu), checkBrush.GetAddressOf()))) {
                    D2D1_POINT_2F p1 = D2D1::Point2F(boxRect.left + 4.0f, boxRect.top + 9.5f);
                    D2D1_POINT_2F p2 = D2D1::Point2F(boxRect.left + 7.5f, boxRect.top + 13.0f);
                    D2D1_POINT_2F p3 = D2D1::Point2F(boxRect.left + 14.0f, boxRect.top + 5.5f);
                    target->DrawLine(p1, p2, checkBrush.Get(), 2.0f);
                    target->DrawLine(p2, p3, checkBrush.Get(), 2.0f);
                }
            }

            if (!node.textContent.empty() && dwriteFactory_) {
                ComPtr<IDWriteTextFormat> textFormat;
                const std::wstring family = node.fontFamily.empty() ? L"Segoe UI" : node.fontFamily;
                if (SUCCEEDED(dwriteFactory_->CreateTextFormat(
                        family.c_str(),
                        nullptr,
                        node.bold ? DWRITE_FONT_WEIGHT_SEMI_BOLD : DWRITE_FONT_WEIGHT_NORMAL,
                        DWRITE_FONT_STYLE_NORMAL,
                        DWRITE_FONT_STRETCH_NORMAL,
                        std::max(8.0f, node.fontSizePx),
                        L"",
                        textFormat.GetAddressOf()))) {
                    textFormat->SetParagraphAlignment(DWRITE_PARAGRAPH_ALIGNMENT_CENTER);
                    textFormat->SetTextAlignment(DWRITE_TEXT_ALIGNMENT_LEADING);
                    ComPtr<ID2D1SolidColorBrush> textBrush;
                    uint32_t tColor = isDisabled ? 0xFF71717Au : node.textArgb;
                    if (SUCCEEDED(target->CreateSolidColorBrush(argbToColorF(tColor), textBrush.GetAddressOf()))) {
                        float textLeft = boxRect.right + 8.0f;
                        float textRight = std::max(textLeft + 1.0f, rect.right - rightPad);
                        D2D1_RECT_F textRect = D2D1::RectF(
                            textLeft,
                            rect.top + node.borderWidth + std::max(0.0f, node.padTop),
                            textRight,
                            std::max(rect.top + 1.0f, rect.bottom - node.borderWidth - std::max(0.0f, node.padBottom)));
                        target->PushAxisAlignedClip(rect, D2D1_ANTIALIAS_MODE_PER_PRIMITIVE);
                        target->DrawTextW(
                            node.textContent.c_str(),
                            static_cast<UINT32>(node.textContent.size()),
                            textFormat.Get(),
                            textRect,
                            textBrush.Get());
                        target->PopAxisAlignedClip();
                    }
                }
            }
        } else if ((node.visualFlags & FLAG_SWITCH_NODE) != 0) {
            const float trackW = 40.0f;
            const float trackH = 22.0f;
            const float leftPad = node.borderWidth + std::max(0.0f, node.padLeft);
            const float rightPad = node.borderWidth + std::max(0.0f, node.padRight);
            const float trackX = rect.left + leftPad;
            const float trackY = rect.top + std::max(0.0f, (rect.bottom - rect.top) - trackH) * 0.5f;
            const D2D1_RECT_F trackRect = D2D1::RectF(trackX, trackY, trackX + trackW, trackY + trackH);
            const bool isChecked = (node.visualFlags & FLAG_CHECKED) != 0;
            const bool isHover = (node.visualFlags & FLAG_HOVER) != 0;
            const bool isDisabled = (node.visualFlags & FLAG_DISABLED) != 0;

            uint32_t trackBg = isChecked
                ? (isDisabled ? 0x804F46E5u : (isHover ? 0xFF4338CAu : 0xFF4F46E5u))
                : (isHover ? 0xFF3F3F46u : 0xFF27272Au);
            ComPtr<ID2D1SolidColorBrush> trackBrush;
            if (SUCCEEDED(target->CreateSolidColorBrush(argbToColorF(trackBg), trackBrush.GetAddressOf()))) {
                target->FillRoundedRectangle(D2D1::RoundedRect(trackRect, 11.0f, 11.0f), trackBrush.Get());
            }

            if (!isChecked) {
                ComPtr<ID2D1SolidColorBrush> borderBrush;
                if (SUCCEEDED(target->CreateSolidColorBrush(argbToColorF(0xFF52525Bu), borderBrush.GetAddressOf()))) {
                    target->DrawRoundedRectangle(D2D1::RoundedRect(trackRect, 11.0f, 11.0f), borderBrush.Get(), 1.0f);
                }
            }

            const float thumbRadius = 7.5f;
            const float thumbX = isChecked ? (trackRect.right - 11.0f) : (trackRect.left + 11.0f);
            const float thumbY = trackRect.top + 11.0f;
            ComPtr<ID2D1SolidColorBrush> thumbBrush;
            uint32_t thumbColor = isDisabled ? 0xFFA1A1AAu : 0xFFFFFFFFu;
            if (SUCCEEDED(target->CreateSolidColorBrush(argbToColorF(thumbColor), thumbBrush.GetAddressOf()))) {
                target->FillEllipse(D2D1::Ellipse(D2D1::Point2F(thumbX, thumbY), thumbRadius, thumbRadius), thumbBrush.Get());
            }

            if (!node.textContent.empty() && dwriteFactory_) {
                ComPtr<IDWriteTextFormat> textFormat;
                const std::wstring family = node.fontFamily.empty() ? L"Segoe UI" : node.fontFamily;
                if (SUCCEEDED(dwriteFactory_->CreateTextFormat(
                        family.c_str(),
                        nullptr,
                        node.bold ? DWRITE_FONT_WEIGHT_SEMI_BOLD : DWRITE_FONT_WEIGHT_NORMAL,
                        DWRITE_FONT_STYLE_NORMAL,
                        DWRITE_FONT_STRETCH_NORMAL,
                        std::max(8.0f, node.fontSizePx),
                        L"",
                        textFormat.GetAddressOf()))) {
                    textFormat->SetParagraphAlignment(DWRITE_PARAGRAPH_ALIGNMENT_CENTER);
                    textFormat->SetTextAlignment(DWRITE_TEXT_ALIGNMENT_LEADING);
                    ComPtr<ID2D1SolidColorBrush> textBrush;
                    uint32_t tColor = isDisabled ? 0xFF71717Au : node.textArgb;
                    if (SUCCEEDED(target->CreateSolidColorBrush(argbToColorF(tColor), textBrush.GetAddressOf()))) {
                        float textLeft = trackRect.right + 10.0f;
                        float textRight = std::max(textLeft + 1.0f, rect.right - rightPad);
                        D2D1_RECT_F textRect = D2D1::RectF(
                            textLeft,
                            rect.top + node.borderWidth + std::max(0.0f, node.padTop),
                            textRight,
                            std::max(rect.top + 1.0f, rect.bottom - node.borderWidth - std::max(0.0f, node.padBottom)));
                        target->PushAxisAlignedClip(rect, D2D1_ANTIALIAS_MODE_PER_PRIMITIVE);
                        target->DrawTextW(
                            node.textContent.c_str(),
                            static_cast<UINT32>(node.textContent.size()),
                            textFormat.Get(),
                            textRect,
                            textBrush.Get());
                        target->PopAxisAlignedClip();
                    }
                }
            }
        } else {
            if (hasVisibleAlpha(node.bgArgb)) {
                ComPtr<ID2D1SolidColorBrush> bgBrush;
                if (SUCCEEDED(target->CreateSolidColorBrush(argbToColorF(node.bgArgb), bgBrush.GetAddressOf()))) {
                    if (effRadius > 0.5f) {
                        target->FillRoundedRectangle(
                            D2D1::RoundedRect(rect, effRadius, effRadius),
                            bgBrush.Get());
                    } else {
                        target->FillRectangle(rect, bgBrush.Get());
                    }
                }
            }
            if ((node.visualFlags & FLAG_PROGRESS_NODE) != 0 && hasVisibleAlpha(node.textArgb)) {
                ComPtr<ID2D1SolidColorBrush> progBrush;
                if (SUCCEEDED(target->CreateSolidColorBrush(argbToColorF(node.textArgb), progBrush.GetAddressOf()))) {
                    float fillLeft = rect.left;
                    float fillRight = rect.left;
                    if (node.progressFraction < 0.0f) {
                        float segW = node.width * 0.35f;
                        fillLeft = rect.left + (node.width - segW) * 0.5f;
                        fillRight = fillLeft + segW;
                    } else {
                        float clamped = std::max(0.0f, std::min(1.0f, node.progressFraction));
                        fillRight = rect.left + node.width * clamped;
                    }
                    if (fillRight > fillLeft + 0.2f) {
                        D2D1_RECT_F fillRect = D2D1::RectF(fillLeft, rect.top, fillRight, rect.bottom);
                        target->PushAxisAlignedClip(rect, D2D1_ANTIALIAS_MODE_PER_PRIMITIVE);
                        if (effRadius > 0.5f) {
                            float fillR = std::min(effRadius, (fillRight - fillLeft) * 0.5f);
                            target->FillRoundedRectangle(D2D1::RoundedRect(fillRect, fillR, effRadius), progBrush.Get());
                        } else {
                            target->FillRectangle(fillRect, progBrush.Get());
                        }
                        target->PopAxisAlignedClip();
                    }
                }
            }
            if (hasVisibleAlpha(node.borderArgb) && node.borderWidth > 0.1f) {
                ComPtr<ID2D1SolidColorBrush> borderBrush;
                if (SUCCEEDED(target->CreateSolidColorBrush(argbToColorF(node.borderArgb), borderBrush.GetAddressOf()))) {
                    float halfStroke = node.borderWidth * 0.5f;
                    D2D1_RECT_F strokeRect = D2D1::RectF(
                        rect.left + halfStroke,
                        rect.top + halfStroke,
                        std::max(rect.left + halfStroke, rect.right - halfStroke),
                        std::max(rect.top + halfStroke, rect.bottom - halfStroke));
                    if (effRadius > 0.5f) {
                        float r = std::max(0.0f, effRadius - halfStroke);
                        target->DrawRoundedRectangle(
                            D2D1::RoundedRect(strokeRect, r, r),
                            borderBrush.Get(),
                            node.borderWidth);
                    } else {
                        target->DrawRectangle(strokeRect, borderBrush.Get(), node.borderWidth);
                    }
                }
            }

            if (node.childIds.empty()
                    && !node.textContent.empty()
                    && (node.visualFlags & (FLAG_TEXT_NODE | FLAG_INPUT_NODE)) != 0
                    && dwriteFactory_) {
                ComPtr<IDWriteTextFormat> textFormat;
                const std::wstring family = node.fontFamily.empty() ? L"Segoe UI" : node.fontFamily;
                if (SUCCEEDED(dwriteFactory_->CreateTextFormat(
                        family.c_str(),
                        nullptr,
                        node.bold ? DWRITE_FONT_WEIGHT_SEMI_BOLD : DWRITE_FONT_WEIGHT_NORMAL,
                        DWRITE_FONT_STYLE_NORMAL,
                        DWRITE_FONT_STRETCH_NORMAL,
                        std::max(8.0f, node.fontSizePx),
                        L"",
                        textFormat.GetAddressOf()))) {
                    if (node.textAlign == L"center") {
                        textFormat->SetTextAlignment(DWRITE_TEXT_ALIGNMENT_CENTER);
                    } else if (node.textAlign == L"right") {
                        textFormat->SetTextAlignment(DWRITE_TEXT_ALIGNMENT_TRAILING);
                    } else {
                        textFormat->SetTextAlignment(DWRITE_TEXT_ALIGNMENT_LEADING);
                    }
                    bool isSingleLineInput = (node.visualFlags & FLAG_INPUT_NODE) != 0
                            && (node.visualFlags & FLAG_TEXT_AREA_NODE) == 0;
                    if (isSingleLineInput || (node.visualFlags & FLAG_BUTTON_NODE) != 0 || node.textAlign == L"center") {
                        textFormat->SetParagraphAlignment(DWRITE_PARAGRAPH_ALIGNMENT_CENTER);
                    } else {
                        textFormat->SetParagraphAlignment(DWRITE_PARAGRAPH_ALIGNMENT_NEAR);
                    }
                    if (isSingleLineInput) {
                        textFormat->SetWordWrapping(DWRITE_WORD_WRAPPING_NO_WRAP);
                    }
                    ComPtr<ID2D1SolidColorBrush> textBrush;
                    if (SUCCEEDED(target->CreateSolidColorBrush(argbToColorF(node.textArgb), textBrush.GetAddressOf()))) {
                        float insetLeft = node.borderWidth + std::max(0.0f, node.padLeft);
                        float insetTop = node.borderWidth + std::max(0.0f, node.padTop);
                        float insetRight = node.borderWidth + std::max(0.0f, node.padRight);
                        float insetBottom = node.borderWidth + std::max(0.0f, node.padBottom);
                        if ((node.visualFlags & FLAG_SELECT_NODE) != 0) {
                            insetRight = std::max(insetRight, node.borderWidth + 24.0f);
                        }
                        D2D1_RECT_F textRect = D2D1::RectF(
                            rect.left + insetLeft,
                            rect.top + insetTop,
                            std::max(rect.left + insetLeft + 1.0f, rect.right - insetRight),
                            std::max(rect.top + insetTop + 1.0f, rect.bottom - insetBottom));
                        target->PushAxisAlignedClip(rect, D2D1_ANTIALIAS_MODE_PER_PRIMITIVE);
                        target->DrawTextW(
                            node.textContent.c_str(),
                            static_cast<UINT32>(node.textContent.size()),
                            textFormat.Get(),
                            textRect,
                            textBrush.Get());
                        target->PopAxisAlignedClip();
                    }
                }
            }

            if ((node.visualFlags & FLAG_SELECT_NODE) != 0) {
                ComPtr<ID2D1SolidColorBrush> arrowBrush;
                if (SUCCEEDED(target->CreateSolidColorBrush(argbToColorF(0xFFA1A1AAu), arrowBrush.GetAddressOf()))) {
                    float ax = rect.right - 14.0f;
                    float ay = rect.top + (rect.bottom - rect.top) * 0.5f;
                    target->DrawLine(D2D1::Point2F(ax - 6.0f, ay - 2.0f), D2D1::Point2F(ax - 2.0f, ay + 2.0f), arrowBrush.Get(), 1.5f);
                    target->DrawLine(D2D1::Point2F(ax - 2.0f, ay + 2.0f), D2D1::Point2F(ax + 2.0f, ay - 2.0f), arrowBrush.Get(), 1.5f);
                }
            }

            if (node.id == focusedNodeId_ && (node.visualFlags & FLAG_INPUT_NODE) != 0) {
                ComPtr<ID2D1SolidColorBrush> caretBrush;
                if (SUCCEEDED(target->CreateSolidColorBrush(argbToColorF(0xFF818CF8u), caretBrush.GetAddressOf()))) {
                    float cx = std::min(rect.right - 4.0f, std::max(rect.left + 8.0f, caretX_));
                    target->DrawLine(
                        D2D1::Point2F(cx, rect.top + 6.0f),
                        D2D1::Point2F(cx, std::max(rect.top + 8.0f, rect.bottom - 6.0f)),
                        caretBrush.Get(),
                        1.5f);
                }
            }
        }
    }

    if (node.clipChildren && hasBounds) {
        target->PushAxisAlignedClip(rect, D2D1_ANTIALIAS_MODE_PER_PRIMITIVE);
    }

    const float childOriginX = absX - node.scrollOffsetX;
    const float childOriginY = absY - node.scrollOffsetY;
    for (int64_t childId : node.childIds) {
        renderNodeRecursive(target, childId, childOriginX, childOriginY);
    }

    if (node.clipChildren && hasBounds) {
        target->PopAxisAlignedClip();
    }
    if (pushedOpacityLayer) {
        target->PopLayer();
    }
}

LRESULT CALLBACK KairoWinEngine::wndProc(HWND hwnd, UINT msg, WPARAM wParam, LPARAM lParam) {
    KairoWinEngine* engine = nullptr;
    if (msg == WM_NCCREATE) {
        auto* createStruct = reinterpret_cast<CREATESTRUCTW*>(lParam);
        engine = static_cast<KairoWinEngine*>(createStruct->lpCreateParams);
        SetWindowLongPtrW(hwnd, GWLP_USERDATA, reinterpret_cast<LONG_PTR>(engine));
    } else {
        engine = reinterpret_cast<KairoWinEngine*>(GetWindowLongPtrW(hwnd, GWLP_USERDATA));
    }
    if (engine != nullptr) {
        return engine->handleMessage(hwnd, msg, wParam, lParam);
    }
    return DefWindowProcW(hwnd, msg, wParam, lParam);
}

LRESULT KairoWinEngine::handleMessage(HWND hwnd, UINT msg, WPARAM wParam, LPARAM lParam) {
    switch (msg) {
        case WM_SIZE: {
            clientWidthPx_ = std::max(1, static_cast<int>(LOWORD(lParam)));
            clientHeightPx_ = std::max(1, static_cast<int>(HIWORD(lParam)));
            targetBitmap_.Reset();
            int widthDip = std::max(1, static_cast<int>(std::lround(static_cast<float>(clientWidthPx_) / dpiScale_)));
            int heightDip = std::max(1, static_cast<int>(std::lround(static_cast<float>(clientHeightPx_) / dpiScale_)));
            notifyResize(widthDip, heightDip, dpiScale_);
            InvalidateRect(hwnd, nullptr, FALSE);
            return 0;
        }
        case WM_DPICHANGED: {
            UINT newDpi = HIWORD(wParam);
            if (newDpi >= 96) {
                dpiScale_ = static_cast<float>(newDpi) / 96.0f;
            }
            const auto* suggested = reinterpret_cast<const RECT*>(lParam);
            if (suggested != nullptr) {
                SetWindowPos(
                    hwnd,
                    nullptr,
                    suggested->left,
                    suggested->top,
                    suggested->right - suggested->left,
                    suggested->bottom - suggested->top,
                    SWP_NOZORDER | SWP_NOACTIVATE);
            }
            targetBitmap_.Reset();
            RECT client{};
            if (GetClientRect(hwnd, &client)) {
                clientWidthPx_ = std::max(1, static_cast<int>(client.right - client.left));
                clientHeightPx_ = std::max(1, static_cast<int>(client.bottom - client.top));
            }
            int widthDip = std::max(1, static_cast<int>(std::lround(static_cast<float>(clientWidthPx_) / dpiScale_)));
            int heightDip = std::max(1, static_cast<int>(std::lround(static_cast<float>(clientHeightPx_) / dpiScale_)));
            notifyResize(widthDip, heightDip, dpiScale_);
            InvalidateRect(hwnd, nullptr, FALSE);
            return 0;
        }
        case WM_PAINT: {
            PAINTSTRUCT ps{};
            BeginPaint(hwnd, &ps);
            renderFrame();
            EndPaint(hwnd, &ps);
            return 0;
        }
        case WM_ERASEBKGND:
            return 1;
        case WM_MOUSEMOVE: {
            if (!trackingMouseLeave_) {
                TRACKMOUSEEVENT tme{};
                tme.cbSize = sizeof(tme);
                tme.dwFlags = TME_LEAVE;
                tme.hwndTrack = hwnd;
                TrackMouseEvent(&tme);
                trackingMouseLeave_ = true;
            }
            jvalue args[2]{};
            args[0].f = static_cast<float>(GET_X_LPARAM(lParam)) / dpiScale_;
            args[1].f = static_cast<float>(GET_Y_LPARAM(lParam)) / dpiScale_;
            notifyMouse("onMouseMove", "(FF)V", args);
            return 0;
        }
        case WM_MOUSELEAVE: {
            trackingMouseLeave_ = false;
            jvalue args[2]{};
            args[0].f = -10000.0f;
            args[1].f = -10000.0f;
            notifyMouse("onMouseMove", "(FF)V", args);
            return 0;
        }
        case WM_LBUTTONDOWN: {
            SetCapture(hwnd);
            jvalue args[3]{};
            args[0].f = static_cast<float>(GET_X_LPARAM(lParam)) / dpiScale_;
            args[1].f = static_cast<float>(GET_Y_LPARAM(lParam)) / dpiScale_;
            args[2].i = 0;
            notifyMouse("onMouseDown", "(FFI)V", args);
            return 0;
        }
        case WM_LBUTTONUP: {
            ReleaseCapture();
            jvalue args[3]{};
            args[0].f = static_cast<float>(GET_X_LPARAM(lParam)) / dpiScale_;
            args[1].f = static_cast<float>(GET_Y_LPARAM(lParam)) / dpiScale_;
            args[2].i = 0;
            notifyMouse("onMouseUp", "(FFI)V", args);
            PostMessage(hwnd, WM_KAIRO_UI_SIGNAL, 0, 0);
            return 0;
        }
        case WM_MOUSEWHEEL: {
            POINT pt{GET_X_LPARAM(lParam), GET_Y_LPARAM(lParam)};
            ScreenToClient(hwnd, &pt);
            short wheelDelta = GET_WHEEL_DELTA_WPARAM(wParam);
            jvalue args[3]{};
            args[0].f = static_cast<float>(pt.x) / dpiScale_;
            args[1].f = static_cast<float>(pt.y) / dpiScale_;
            args[2].f = (static_cast<float>(wheelDelta) / 120.0f) * 48.0f;
            notifyMouse("onMouseWheel", "(FFF)V", args);
            PostMessage(hwnd, WM_KAIRO_UI_SIGNAL, 0, 0);
            return 0;
        }
        case WM_KEYDOWN: {
            bool shift = (GetKeyState(VK_SHIFT) & 0x8000) != 0;
            bool ctrl = (GetKeyState(VK_CONTROL) & 0x8000) != 0;
            notifyKeyDown(static_cast<int>(wParam), shift, ctrl);
            PostMessage(hwnd, WM_KAIRO_UI_SIGNAL, 0, 0);
            return 0;
        }
        case WM_CHAR: {
            notifyCharInput(static_cast<jchar>(wParam));
            PostMessage(hwnd, WM_KAIRO_UI_SIGNAL, 0, 0);
            return 0;
        }
        case WM_KAIRO_UI_SIGNAL: {
            notifyNoArg("onUiSignal");
            return 0;
        }
        case WM_CLOSE: {
            notifyNoArg("onCloseRequested");
            DestroyWindow(hwnd);
            return 0;
        }
        case WM_DESTROY: {
            hwnd_ = nullptr;
            closed_ = true;
            discardDeviceResources();
            PostQuitMessage(0);
            return 0;
        }
        default:
            return DefWindowProcW(hwnd, msg, wParam, lParam);
    }
}

JNIEnv* KairoWinEngine::attachCurrentThread(bool& didAttach) {
    didAttach = false;
    if (jvm_ == nullptr) {
        return nullptr;
    }
    JNIEnv* env = nullptr;
    jint status = jvm_->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6);
    if (status == JNI_EDETACHED) {
        if (jvm_->AttachCurrentThread(reinterpret_cast<void**>(&env), nullptr) == JNI_OK) {
            didAttach = true;
            return env;
        }
        return nullptr;
    }
    return status == JNI_OK ? env : nullptr;
}

void KairoWinEngine::detachIfNeeded(bool didAttach) {
    if (didAttach && jvm_ != nullptr) {
        jvm_->DetachCurrentThread();
    }
}

void KairoWinEngine::notifyMouse(const char* methodName, const char* sig, jvalue* args) {
    if (listenerRef_ == nullptr || jvm_ == nullptr) return;
    bool attached = false;
    JNIEnv* env = attachCurrentThread(attached);
    if (env == nullptr) return;
    jclass cls = env->GetObjectClass(listenerRef_);
    jmethodID mid = env->GetMethodID(cls, methodName, sig);
    if (mid != nullptr) {
        env->CallVoidMethodA(listenerRef_, mid, args);
    }
    if (env->ExceptionCheck()) env->ExceptionClear();
    env->DeleteLocalRef(cls);
    detachIfNeeded(attached);
}

void KairoWinEngine::notifyResize(int widthDip, int heightDip, float dpiScaleVal) {
    if (listenerRef_ == nullptr || jvm_ == nullptr) return;
    bool attached = false;
    JNIEnv* env = attachCurrentThread(attached);
    if (env == nullptr) return;
    jclass cls = env->GetObjectClass(listenerRef_);
    jmethodID mid = env->GetMethodID(cls, "onResize", "(IIF)V");
    if (mid != nullptr) {
        env->CallVoidMethod(listenerRef_, mid, static_cast<jint>(widthDip),
            static_cast<jint>(heightDip), static_cast<jfloat>(dpiScaleVal));
    }
    if (env->ExceptionCheck()) env->ExceptionClear();
    env->DeleteLocalRef(cls);
    detachIfNeeded(attached);
}

void KairoWinEngine::notifyKeyDown(int vkCode, bool shift, bool ctrl) {
    if (listenerRef_ == nullptr || jvm_ == nullptr) return;
    bool attached = false;
    JNIEnv* env = attachCurrentThread(attached);
    if (env == nullptr) return;
    jclass cls = env->GetObjectClass(listenerRef_);
    jmethodID mid = env->GetMethodID(cls, "onKeyDown", "(IZZ)V");
    if (mid != nullptr) {
        env->CallVoidMethod(listenerRef_, mid, static_cast<jint>(vkCode),
            static_cast<jboolean>(shift), static_cast<jboolean>(ctrl));
    }
    if (env->ExceptionCheck()) env->ExceptionClear();
    env->DeleteLocalRef(cls);
    detachIfNeeded(attached);
}

void KairoWinEngine::notifyCharInput(jchar ch) {
    if (listenerRef_ == nullptr || jvm_ == nullptr) return;
    bool attached = false;
    JNIEnv* env = attachCurrentThread(attached);
    if (env == nullptr) return;
    jclass cls = env->GetObjectClass(listenerRef_);
    jmethodID mid = env->GetMethodID(cls, "onCharInput", "(C)V");
    if (mid != nullptr) {
        env->CallVoidMethod(listenerRef_, mid, ch);
    }
    if (env->ExceptionCheck()) env->ExceptionClear();
    env->DeleteLocalRef(cls);
    detachIfNeeded(attached);
}

void KairoWinEngine::notifyNoArg(const char* methodName) {
    if (listenerRef_ == nullptr || jvm_ == nullptr) return;
    bool attached = false;
    JNIEnv* env = attachCurrentThread(attached);
    if (env == nullptr) return;
    jclass cls = env->GetObjectClass(listenerRef_);
    jmethodID mid = env->GetMethodID(cls, methodName, "()V");
    if (mid != nullptr) {
        env->CallVoidMethod(listenerRef_, mid);
    }
    if (env->ExceptionCheck()) env->ExceptionClear();
    env->DeleteLocalRef(cls);
    detachIfNeeded(attached);
}

std::wstring KairoWinEngine::toWide(JNIEnv* env, jstring str) {
    if (env == nullptr || str == nullptr) {
        return {};
    }
    jsize len = env->GetStringLength(str);
    if (len <= 0) {
        return {};
    }
    const jchar* chars = env->GetStringChars(str, nullptr);
    if (chars == nullptr) {
        return {};
    }
    std::wstring result(reinterpret_cast<const wchar_t*>(chars), static_cast<size_t>(len));
    env->ReleaseStringChars(str, chars);
    return result;
}

bool KairoWinEngine::setClipboardText(const std::wstring& text) {
    if (!OpenClipboard(nullptr)) {
        return false;
    }
    EmptyClipboard();
    const size_t bytes = (text.size() + 1) * sizeof(wchar_t);
    HGLOBAL mem = GlobalAlloc(GMEM_MOVEABLE, bytes);
    if (mem == nullptr) {
        CloseClipboard();
        return false;
    }
    void* dst = GlobalLock(mem);
    if (dst != nullptr) {
        std::memcpy(dst, text.c_str(), bytes);
        GlobalUnlock(mem);
        SetClipboardData(CF_UNICODETEXT, mem);
    } else {
        GlobalFree(mem);
    }
    CloseClipboard();
    return true;
}

std::wstring KairoWinEngine::getClipboardText(bool& hasText) {
    hasText = false;
    if (!IsClipboardFormatAvailable(CF_UNICODETEXT) || !OpenClipboard(nullptr)) {
        return {};
    }
    std::wstring out;
    HANDLE data = GetClipboardData(CF_UNICODETEXT);
    if (data != nullptr) {
        const auto* ptr = static_cast<const wchar_t*>(GlobalLock(data));
        if (ptr != nullptr) {
            out.assign(ptr);
            hasText = true;
            GlobalUnlock(data);
        }
    }
    CloseClipboard();
    return out;
}

} // namespace kairo::win

using namespace kairo::win;

extern "C" {

JNIEXPORT jlong JNICALL Java_dev_kairo_renderer_windows_WindowsNativeEngine_nativeCreateEngine(
    JNIEnv*, jclass) {
    auto* engine = new KairoWinEngine();
    return reinterpret_cast<jlong>(engine);
}

JNIEXPORT void JNICALL Java_dev_kairo_renderer_windows_WindowsNativeEngine_nativeDestroyEngine(
    JNIEnv*, jclass, jlong handle) {
    auto* engine = reinterpret_cast<KairoWinEngine*>(handle);
    delete engine;
}

JNIEXPORT jboolean JNICALL Java_dev_kairo_renderer_windows_WindowsNativeEngine_nativeCreateWindow(
    JNIEnv* env, jclass, jlong handle, jstring title, jint widthDip, jint heightDip,
    jboolean headlessOffscreen, jobject listener) {
    auto* engine = reinterpret_cast<KairoWinEngine*>(handle);
    if (engine == nullptr) return JNI_FALSE;
    return engine->createWindow(
        env, KairoWinEngine::toWide(env, title), widthDip, heightDip,
        headlessOffscreen == JNI_TRUE, listener) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL Java_dev_kairo_renderer_windows_WindowsNativeEngine_nativePollEvents(
    JNIEnv*, jclass, jlong handle) {
    auto* engine = reinterpret_cast<KairoWinEngine*>(handle);
    return (engine != nullptr && engine->pollEvents()) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL Java_dev_kairo_renderer_windows_WindowsNativeEngine_nativeRunEventLoop(
    JNIEnv*, jclass, jlong handle) {
    auto* engine = reinterpret_cast<KairoWinEngine*>(handle);
    return engine != nullptr ? static_cast<jint>(engine->runEventLoop()) : 0;
}

JNIEXPORT void JNICALL Java_dev_kairo_renderer_windows_WindowsNativeEngine_nativePostUiSignal(
    JNIEnv*, jclass, jlong handle) {
    auto* engine = reinterpret_cast<KairoWinEngine*>(handle);
    if (engine != nullptr) engine->postUiSignal();
}

JNIEXPORT void JNICALL Java_dev_kairo_renderer_windows_WindowsNativeEngine_nativeCloseWindow(
    JNIEnv*, jclass, jlong handle) {
    auto* engine = reinterpret_cast<KairoWinEngine*>(handle);
    if (engine != nullptr) engine->closeWindow();
}

JNIEXPORT void JNICALL Java_dev_kairo_renderer_windows_WindowsNativeEngine_nativeSetWindowTitle(
    JNIEnv* env, jclass, jlong handle, jstring title) {
    auto* engine = reinterpret_cast<KairoWinEngine*>(handle);
    if (engine != nullptr) engine->setWindowTitle(KairoWinEngine::toWide(env, title));
}

JNIEXPORT jfloat JNICALL Java_dev_kairo_renderer_windows_WindowsNativeEngine_nativeDpiScale(
    JNIEnv*, jclass, jlong handle) {
    auto* engine = reinterpret_cast<KairoWinEngine*>(handle);
    return engine != nullptr ? static_cast<jfloat>(engine->dpiScale()) : 1.0f;
}

JNIEXPORT void JNICALL Java_dev_kairo_renderer_windows_WindowsNativeEngine_nativeClear(
    JNIEnv*, jclass, jlong handle) {
    auto* engine = reinterpret_cast<KairoWinEngine*>(handle);
    if (engine != nullptr) engine->clearScene();
}

JNIEXPORT void JNICALL Java_dev_kairo_renderer_windows_WindowsNativeEngine_nativeSetRoot(
    JNIEnv*, jclass, jlong handle, jlong rootId) {
    auto* engine = reinterpret_cast<KairoWinEngine*>(handle);
    if (engine != nullptr) engine->setRoot(static_cast<int64_t>(rootId));
}

JNIEXPORT void JNICALL Java_dev_kairo_renderer_windows_WindowsNativeEngine_nativeUpsertNode(
    JNIEnv* env, jclass, jlong handle, jlong id,
    jfloat x, jfloat y, jfloat width, jfloat height,
    jint bgArgb, jint borderArgb, jfloat borderWidth, jfloat cornerRadius,
    jfloat opacity, jint visualFlags, jboolean clipChildren, jboolean visible,
    jint textArgb, jfloat fontSizePx, jboolean bold,
    jstring fontFamily, jstring textAlign, jstring textContent,
    jfloat padTop, jfloat padRight, jfloat padBottom, jfloat padLeft,
    jfloat progressFraction) {
    auto* engine = reinterpret_cast<KairoWinEngine*>(handle);
    if (engine == nullptr) return;
    KairoSceneNode node;
    node.id = static_cast<int64_t>(id);
    node.x = x;
    node.y = y;
    node.width = width;
    node.height = height;
    node.bgArgb = static_cast<uint32_t>(bgArgb);
    node.borderArgb = static_cast<uint32_t>(borderArgb);
    node.borderWidth = borderWidth;
    node.cornerRadius = cornerRadius;
    node.opacity = opacity;
    node.visualFlags = visualFlags;
    node.clipChildren = (clipChildren == JNI_TRUE);
    node.visible = (visible == JNI_TRUE);
    node.textArgb = static_cast<uint32_t>(textArgb);
    node.fontSizePx = fontSizePx;
    node.bold = (bold == JNI_TRUE);
    node.fontFamily = KairoWinEngine::toWide(env, fontFamily);
    node.textAlign = KairoWinEngine::toWide(env, textAlign);
    node.textContent = KairoWinEngine::toWide(env, textContent);
    node.padTop = padTop;
    node.padRight = padRight;
    node.padBottom = padBottom;
    node.padLeft = padLeft;
    node.progressFraction = progressFraction;
    engine->upsertNode(node);
}

JNIEXPORT void JNICALL Java_dev_kairo_renderer_windows_WindowsNativeEngine_nativeSetChildren(
    JNIEnv* env, jclass, jlong handle, jlong parentId, jlongArray childIds) {
    auto* engine = reinterpret_cast<KairoWinEngine*>(handle);
    if (engine == nullptr || childIds == nullptr) return;
    jsize len = env->GetArrayLength(childIds);
    std::vector<int64_t> ids;
    ids.reserve(static_cast<size_t>(std::max(0, len)));
    if (len > 0) {
        jlong* elems = env->GetLongArrayElements(childIds, nullptr);
        if (elems != nullptr) {
            for (jsize i = 0; i < len; ++i) {
                ids.push_back(static_cast<int64_t>(elems[i]));
            }
            env->ReleaseLongArrayElements(childIds, elems, JNI_ABORT);
        }
    }
    engine->setChildren(static_cast<int64_t>(parentId), ids);
}

JNIEXPORT void JNICALL Java_dev_kairo_renderer_windows_WindowsNativeEngine_nativeSetScrollOffset(
    JNIEnv*, jclass, jlong handle, jlong nodeId, jfloat offsetX, jfloat offsetY) {
    auto* engine = reinterpret_cast<KairoWinEngine*>(handle);
    if (engine != nullptr) engine->setScrollOffset(static_cast<int64_t>(nodeId), offsetX, offsetY);
}

JNIEXPORT void JNICALL Java_dev_kairo_renderer_windows_WindowsNativeEngine_nativeSetFocusedNode(
    JNIEnv*, jclass, jlong handle, jlong nodeId, jfloat caretX, jfloat caretY, jfloat caretHeight) {
    auto* engine = reinterpret_cast<KairoWinEngine*>(handle);
    if (engine != nullptr) engine->setFocusedNode(static_cast<int64_t>(nodeId), caretX, caretY, caretHeight);
}

JNIEXPORT void JNICALL Java_dev_kairo_renderer_windows_WindowsNativeEngine_nativeRemoveNode(
    JNIEnv*, jclass, jlong handle, jlong nodeId) {
    auto* engine = reinterpret_cast<KairoWinEngine*>(handle);
    if (engine != nullptr) engine->removeNode(static_cast<int64_t>(nodeId));
}

JNIEXPORT jlong JNICALL Java_dev_kairo_renderer_windows_WindowsNativeEngine_nativeHitTest(
    JNIEnv*, jclass, jlong handle, jfloat dipX, jfloat dipY) {
    auto* engine = reinterpret_cast<KairoWinEngine*>(handle);
    return engine != nullptr ? static_cast<jlong>(engine->hitTest(dipX, dipY)) : -1;
}

JNIEXPORT jfloatArray JNICALL Java_dev_kairo_renderer_windows_WindowsNativeEngine_nativeMeasureText(
    JNIEnv* env, jclass, jlong handle, jstring text, jstring fontFamily,
    jfloat fontSizePx, jboolean bold, jfloat maxWidth) {
    auto* engine = reinterpret_cast<KairoWinEngine*>(handle);
    if (engine == nullptr) return nullptr;
    float w = 0.0f;
    float h = 0.0f;
    if (!engine->measureText(
            KairoWinEngine::toWide(env, text),
            KairoWinEngine::toWide(env, fontFamily),
            fontSizePx,
            bold == JNI_TRUE,
            maxWidth,
            w,
            h)) {
        return nullptr;
    }
    jfloatArray out = env->NewFloatArray(2);
    if (out != nullptr) {
        jfloat pair[2]{w, h};
        env->SetFloatArrayRegion(out, 0, 2, pair);
    }
    return out;
}

JNIEXPORT jboolean JNICALL Java_dev_kairo_renderer_windows_WindowsNativeEngine_nativeRenderFrame(
    JNIEnv*, jclass, jlong handle) {
    auto* engine = reinterpret_cast<KairoWinEngine*>(handle);
    return (engine != nullptr && engine->renderFrame()) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jbyteArray JNICALL Java_dev_kairo_renderer_windows_WindowsNativeEngine_nativeSnapshotBgra(
    JNIEnv* env, jclass, jlong handle, jint widthPx, jint heightPx) {
    auto* engine = reinterpret_cast<KairoWinEngine*>(handle);
    if (engine == nullptr) return env->NewByteArray(0);
    std::vector<uint8_t> pixels = engine->snapshotBgra(widthPx, heightPx);
    jbyteArray arr = env->NewByteArray(static_cast<jsize>(pixels.size()));
    if (arr != nullptr && !pixels.empty()) {
        env->SetByteArrayRegion(arr, 0, static_cast<jsize>(pixels.size()),
            reinterpret_cast<const jbyte*>(pixels.data()));
    }
    return arr;
}

JNIEXPORT jboolean JNICALL Java_dev_kairo_renderer_windows_WindowsNativeEngine_nativeSetClipboardText(
    JNIEnv* env, jclass, jstring text) {
    return KairoWinEngine::setClipboardText(KairoWinEngine::toWide(env, text)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL Java_dev_kairo_renderer_windows_WindowsNativeEngine_nativeGetClipboardText(
    JNIEnv* env, jclass) {
    bool hasText = false;
    std::wstring text = KairoWinEngine::getClipboardText(hasText);
    if (!hasText) {
        return nullptr;
    }
    return env->NewString(reinterpret_cast<const jchar*>(text.data()), static_cast<jsize>(text.size()));
}

} // extern "C"
