// Joue un clip avec AVFoundation, le lecteur du système, dans une fenêtre flottante qui ne
// prend ni le focus ni les clics. AVFoundation compense la latence de la sortie son, comme
// QuickTime ou Safari : c'est la référence pour mesurer la synchronisation d'une recopie.
// Usage : swift play-clip.swift <fichier> [secondes]
import AppKit
import AVFoundation

let arguments = CommandLine.arguments
let url = URL(fileURLWithPath: arguments[1])
let seconds = arguments.count > 2 ? Double(arguments[2]) ?? 20 : 20
let app = NSApplication.shared
app.setActivationPolicy(.accessory)
let frame = NSRect(x: 80, y: 300, width: 960, height: 540)
let window = NSWindow(contentRect: frame, styleMask: [.borderless], backing: .buffered, defer: false)
window.level = .floating
window.ignoresMouseEvents = true
window.backgroundColor = .black
let player = AVPlayer(url: url)
let view = NSView(frame: NSRect(origin: .zero, size: frame.size))
view.wantsLayer = true
let layer = AVPlayerLayer(player: player)
layer.frame = view.bounds
view.layer?.addSublayer(layer)
window.contentView = view
window.orderFrontRegardless()
player.play()
DispatchQueue.main.asyncAfter(deadline: .now() + seconds) { exit(0) }
app.run()
