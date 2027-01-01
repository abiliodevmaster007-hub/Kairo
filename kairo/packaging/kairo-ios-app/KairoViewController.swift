import UIKit

/// Hosts Kairo's Metal-backed KairoMetalHostView and binds it to the C ABI bridge
/// exported by KairoIos.xcframework, alongside the embedded enterprise-dashboard
/// declarative resources under Bundle.main/kairo/.
final class KairoViewController: UIViewController {
    private let metalHost = KairoMetalHostView()
    private var surfaceHandle: Int64 = 0

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .systemBackground

        metalHost.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(metalHost)
        NSLayoutConstraint.activate([
            metalHost.topAnchor.constraint(equalTo: view.topAnchor),
            metalHost.bottomAnchor.constraint(equalTo: view.bottomAnchor),
            metalHost.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            metalHost.trailingAnchor.constraint(equalTo: view.trailingAnchor)
        ])

        let scale = Float(view.window?.screen.scale ?? UIScreen.main.scale)
        let widthPx = max(1, Int32(view.bounds.width * CGFloat(scale)))
        let heightPx = max(1, Int32(view.bounds.height * CGFloat(scale)))
        let layerPtr = Unmanaged.passUnretained(metalHost.metalLayer).toOpaque()
        surfaceHandle = kairo_ios_create_surface(layerPtr, widthPx, heightPx, scale)

        metalHost.onDisplayLinkTick = { [weak self] in
            guard let self = self, self.surfaceHandle != 0 else { return }
            kairo_ios_begin_frame(self.surfaceHandle)
            kairo_ios_end_frame(self.surfaceHandle)
        }
        metalHost.onTraitsChanged = { [weak self] in
            self?.syncSurfaceSize()
        }

        if let routesUrl = Bundle.main.url(forResource: "routes", withExtension: "xml", subdirectory: "kairo"),
           let routesText = try? String(contentsOf: routesUrl, encoding: .utf8) {
            NSLog("[KairoIOS] Loaded enterprise-dashboard routes (%lu bytes)", routesText.utf8.count)
        } else {
            NSLog("[KairoIOS] WARNING: Missing bundled kairo/routes.xml")
        }

        metalHost.startDisplayLink()
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        syncSurfaceSize()
    }

    override func didReceiveMemoryWarning() {
        super.didReceiveMemoryWarning()
        if surfaceHandle != 0 {
            kairo_ios_release_caches(surfaceHandle)
        }
    }

    deinit {
        metalHost.stopDisplayLink()
        if surfaceHandle != 0 {
            kairo_ios_dispose_surface(surfaceHandle)
        }
    }

    private func syncSurfaceSize() {
        guard surfaceHandle != 0 else { return }
        let scale = Float(view.window?.screen.scale ?? UIScreen.main.scale)
        let widthPx = max(1, Int32(view.bounds.width * CGFloat(scale)))
        let heightPx = max(1, Int32(view.bounds.height * CGFloat(scale)))
        kairo_ios_resize_surface(surfaceHandle, widthPx, heightPx, scale)
    }
}
