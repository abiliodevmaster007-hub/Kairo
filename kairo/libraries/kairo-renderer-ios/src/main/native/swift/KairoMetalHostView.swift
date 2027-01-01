#if canImport(UIKit)
import UIKit
import QuartzCore

/// Host UIView providing a Metal-backed CAMetalLayer, 60/120 Hz CADisplayLink pacing,
/// touch/iPad pointer interaction, transparent native UITextField IME/AutoFill overlay,
/// and synchronized UIAccessibilityElement tree for VoiceOver on iOS 16+.
public final class KairoMetalHostView: UIView, UITextFieldDelegate {
    public struct AccessibilityEntry: Decodable {
        public let id: Int64
        public let role: String
        public let label: String
        public let value: String
        public let hint: String
        public let x: Double
        public let y: Double
        public let w: Double
        public let h: Double
        public let enabled: Bool
        public let focusable: Bool
        public let clickable: Bool
        public let scrollable: Bool
        public let traits: [String]
    }

    public var onDisplayLinkTick: (() -> Void)?
    public var onTouchEvent: ((String, CGPoint) -> Void)?
    public var onTextInputChanged: ((String, Int, Int, Int, Int) -> Void)?
    public var onTextInputSubmit: (() -> Void)?
    public var onAccessibilityAction: ((Int64, String) -> Void)?
    public var onTraitsChanged: (() -> Void)?

    private var displayLink: CADisplayLink?
    private let imeField = UITextField()
    private var syncedElements: [UIAccessibilityElement] = []

    public override class var layerClass: AnyClass {
        CAMetalLayer.self
    }

    public var metalLayer: CAMetalLayer {
        // Safe because layerClass is overridden to CAMetalLayer.self
        return layer as! CAMetalLayer
    }

    public override init(frame: CGRect) {
        super.init(frame: frame)
        configureHost()
    }

    public required init?(coder: NSCoder) {
        super.init(coder: coder)
        configureHost()
    }

    private func configureHost() {
        isMultipleTouchEnabled = true
        backgroundColor = .clear
        metalLayer.isOpaque = false
        metalLayer.framebufferOnly = false
        metalLayer.pixelFormat = .bgra8Unorm

        // Transparent native UIKit responder for IME, dictation, AutoFill, paste menus
        imeField.isHidden = true
        imeField.textColor = .clear
        imeField.tintColor = .clear
        imeField.backgroundColor = .clear
        imeField.autocorrectionType = .default
        imeField.delegate = self
        imeField.addTarget(self, action: #selector(handleImeEditingChanged), for: .editingChanged)
        addSubview(imeField)

        if #available(iOS 13.4, *) {
            let hover = UIHoverGestureRecognizer(target: self, action: #selector(handlePointerHover(_:)))
            addGestureRecognizer(hover)
        }
    }

    public func startDisplayLink() {
        stopDisplayLink()
        let link = CADisplayLink(target: self, selector: #selector(handleFrameTick))
        if #available(iOS 15.0, *) {
            link.preferredFrameRateRange = CAFrameRateRange(minimum: 60, maximum: 120, preferred: 120)
        }
        link.add(to: .main, forMode: .common)
        displayLink = link
    }

    public func stopDisplayLink() {
        displayLink?.invalidate()
        displayLink = nil
    }

    @objc private func handleFrameTick() {
        onDisplayLinkTick?()
    }

    public override func traitCollectionDidChange(_ previousTraitCollection: UITraitCollection?) {
        super.traitCollectionDidChange(previousTraitCollection)
        onTraitsChanged?()
    }

    public override func safeAreaInsetsDidChange() {
        super.safeAreaInsetsDidChange()
        onTraitsChanged?()
    }

    // MARK: - Touch & iPad Pointer Forwarding

    public override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent?) {
        if let point = touches.first?.location(in: self) {
            onTouchEvent?("down", point)
        }
    }

    public override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent?) {
        if let point = touches.first?.location(in: self) {
            onTouchEvent?("up", point)
        }
    }

    public override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent?) {
        if let point = touches.first?.location(in: self) {
            onTouchEvent?("cancel", point)
        }
    }

    @objc private func handlePointerHover(_ recognizer: UIHoverGestureRecognizer) {
        let point = recognizer.location(in: self)
        onTouchEvent?("hover", point)
    }

    // MARK: - Native IME / TextInput Overlay

    public func syncTextOverlay(
        active: Bool,
        frame: CGRect,
        text: String,
        selectionStart: Int,
        selectionEnd: Int,
        keyboardType: String,
        secure: Bool
    ) {
        DispatchQueue.main.async {
            guard active else {
                self.imeField.resignFirstResponder()
                self.imeField.isHidden = true
                return
            }
            self.imeField.frame = frame
            self.imeField.isHidden = false
            self.imeField.isSecureTextEntry = secure
            switch keyboardType.lowercased() {
            case "email": self.imeField.keyboardType = .emailAddress
            case "number", "numeric": self.imeField.keyboardType = .numberPad
            case "decimal": self.imeField.keyboardType = .decimalPad
            case "phone", "tel": self.imeField.keyboardType = .phonePad
            case "url": self.imeField.keyboardType = .URL
            default: self.imeField.keyboardType = .default
            }
            if self.imeField.text != text && self.imeField.markedTextRange == nil {
                self.imeField.text = text
            }
            if !self.imeField.isFirstResponder {
                self.imeField.becomeFirstResponder()
            }
        }
    }

    @objc private func handleImeEditingChanged() {
        let value = imeField.text ?? ""
        var selStart = value.count
        var selEnd = value.count
        if let range = imeField.selectedTextRange {
            selStart = imeField.offset(from: imeField.beginningOfDocument, to: range.start)
            selEnd = imeField.offset(from: imeField.beginningOfDocument, to: range.end)
        }
        var markedStart = -1
        var markedLen = 0
        if let marked = imeField.markedTextRange {
            markedStart = imeField.offset(from: imeField.beginningOfDocument, to: marked.start)
            markedLen = imeField.offset(from: marked.start, to: marked.end)
        }
        onTextInputChanged?(value, selStart, selEnd, markedStart, markedLen)
    }

    public func textFieldShouldReturn(_ textField: UITextField) -> Bool {
        onTextInputSubmit?()
        return true
    }

    // MARK: - VoiceOver Accessibility Tree Sync

    public func syncAccessibilityTree(json: String) {
        guard let data = json.data(using: .utf8),
              let entries = try? JSONDecoder().decode([AccessibilityEntry].self, from: data) else {
            return
        }
        DispatchQueue.main.async {
            self.accessibilityElements = entries.map { entry in
                let element = KairoAccessibilityElement(
                    accessibilityContainer: self,
                    nodeId: entry.id,
                    onAction: { [weak self] action in self?.onAccessibilityAction?(entry.id, action) }
                )
                element.accessibilityLabel = entry.label
                element.accessibilityValue = entry.value.isEmpty ? nil : entry.value
                element.accessibilityHint = entry.hint.isEmpty ? nil : entry.hint
                element.accessibilityFrameInContainerSpace = CGRect(x: entry.x, y: entry.y, width: entry.w, height: entry.h)
                var traits: UIAccessibilityTraits = []
                if entry.traits.contains("button") { traits.insert(.button) }
                if entry.traits.contains("header") { traits.insert(.header) }
                if entry.traits.contains("image") { traits.insert(.image) }
                if entry.traits.contains("notEnabled") { traits.insert(.notEnabled) }
                element.accessibilityTraits = traits
                return element
            }
            UIAccessibility.post(notification: .layoutChanged, argument: nil)
        }
    }
}

private final class KairoAccessibilityElement: UIAccessibilityElement {
    private let nodeId: Int64
    private let onAction: (String) -> Void

    init(accessibilityContainer container: Any, nodeId: Int64, onAction: @escaping (String) -> Void) {
        self.nodeId = nodeId
        self.onAction = onAction
        super.init(accessibilityContainer: container)
    }

    override func accessibilityActivate() -> Bool {
        onAction("activate")
        return true
    }
}
#endif
