import MetalKit
import UIKit

private struct NuvioVoiceSearchWaveUniforms {
    var resolution: SIMD2<Float>
    var time: Float
    var audioLevel: Float
    var displayScale: Float
    var visualScale: Float
    var tint: SIMD4<Float>
}

/**
 * Dedicated Metal renderer for the native iOS navigation surface. The shader draws the
 * continuous light field in one full-screen triangle; it does not tessellate ribbon paths on
 * the CPU. MTKView owns frame pacing and is paused whenever the surface is not animating.
 */
final class NuvioVoiceSearchMetalRenderer: NSObject, MTKViewDelegate {
    private let commandQueue: MTLCommandQueue
    private let pipeline: MTLRenderPipelineState
    private let inputLock = NSLock()
    private var targetAudioLevel: Float = 0
    private var tint = SIMD4<Float>(0.30, 0.72, 1.0, 1.0)
    private var reduceMotionEnabled = false
    private var displayedAudioLevel: Float = 0
    private var elapsedTime: Float = 0
    private var lastFrameTime: CFTimeInterval = 0

    init?(device: MTLDevice, pixelFormat: MTLPixelFormat) {
        guard let queue = device.makeCommandQueue(),
              let library = device.makeDefaultLibrary(),
              let vertex = library.makeFunction(name: "nuvioVoiceSearchVertex"),
              let fragment = library.makeFunction(name: "nuvioVoiceSearchFragment") else {
            return nil
        }

        let descriptor = MTLRenderPipelineDescriptor()
        descriptor.vertexFunction = vertex
        descriptor.fragmentFunction = fragment
        descriptor.colorAttachments[0].pixelFormat = pixelFormat
        descriptor.colorAttachments[0].isBlendingEnabled = true
        descriptor.colorAttachments[0].rgbBlendOperation = .add
        descriptor.colorAttachments[0].alphaBlendOperation = .add
        descriptor.colorAttachments[0].sourceRGBBlendFactor = .one
        descriptor.colorAttachments[0].destinationRGBBlendFactor = .oneMinusSourceAlpha
        descriptor.colorAttachments[0].sourceAlphaBlendFactor = .one
        descriptor.colorAttachments[0].destinationAlphaBlendFactor = .oneMinusSourceAlpha

        guard let state = try? device.makeRenderPipelineState(descriptor: descriptor) else {
            return nil
        }
        commandQueue = queue
        pipeline = state
        super.init()
    }

    func setAudioLevel(_ level: CGFloat) {
        inputLock.lock()
        targetAudioLevel = Float(min(1, max(0, level)))
        inputLock.unlock()
    }

    func setTintColor(_ color: UIColor) {
        var red: CGFloat = 0.30
        var green: CGFloat = 0.72
        var blue: CGFloat = 1.0
        var alpha: CGFloat = 1.0
        color.getRed(&red, green: &green, blue: &blue, alpha: &alpha)
        inputLock.lock()
        tint = SIMD4<Float>(Float(red), Float(green), Float(blue), 1)
        inputLock.unlock()
    }

    func setReduceMotionEnabled(_ enabled: Bool) {
        inputLock.lock()
        reduceMotionEnabled = enabled
        inputLock.unlock()
    }

    func resetAnimation() {
        inputLock.lock()
        elapsedTime = 0
        lastFrameTime = 0
        displayedAudioLevel = targetAudioLevel
        inputLock.unlock()
    }

    func mtkView(_ view: MTKView, drawableSizeWillChange size: CGSize) {}

    func draw(in view: MTKView) {
        guard let pass = view.currentRenderPassDescriptor,
              let drawable = view.currentDrawable,
              let commandBuffer = commandQueue.makeCommandBuffer(),
              let encoder = commandBuffer.makeRenderCommandEncoder(descriptor: pass) else {
            return
        }

        let now = CACurrentMediaTime()
        let delta: Float

        inputLock.lock()
        if lastFrameTime > 0, now.isFinite {
            delta = Float(min(1.0 / 15.0, max(0, now - lastFrameTime)))
        } else {
            delta = Float(1.0 / Double(max(1, view.preferredFramesPerSecond)))
        }
        lastFrameTime = now

        if reduceMotionEnabled {
            displayedAudioLevel = targetAudioLevel
            elapsedTime = 0
        } else {
            let timeConstant: Float = targetAudioLevel > displayedAudioLevel ? 0.050 : 0.185
            let blend = 1 - exp(-delta / timeConstant)
            displayedAudioLevel += (targetAudioLevel - displayedAudioLevel) * blend
            elapsedTime = (elapsedTime + delta).truncatingRemainder(dividingBy: 4.8)
        }
        let frameTime = elapsedTime
        let frameAudioLevel = displayedAudioLevel
        let frameTint = tint
        inputLock.unlock()

        var uniforms = NuvioVoiceSearchWaveUniforms(
            resolution: SIMD2<Float>(
                Float(max(1, view.drawableSize.width)),
                Float(max(1, view.drawableSize.height))
            ),
            time: frameTime,
            audioLevel: frameAudioLevel,
            displayScale: Float(max(1, view.contentScaleFactor)),
            visualScale: Float(min(
                1.0,
                max(1.0 / 3.0, min(view.bounds.width / 96.0, view.bounds.height / 30.0))
            )),
            tint: frameTint
        )
        encoder.setRenderPipelineState(pipeline)
        encoder.setFragmentBytes(
            &uniforms,
            length: MemoryLayout<NuvioVoiceSearchWaveUniforms>.stride,
            index: 0
        )
        encoder.drawPrimitives(type: .triangle, vertexStart: 0, vertexCount: 3)
        encoder.endEncoding()
        commandBuffer.present(drawable)
        commandBuffer.commit()
    }
}
