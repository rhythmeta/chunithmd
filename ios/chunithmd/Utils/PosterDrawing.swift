import CoreGraphics

extension CGContext {
    /// Draws the image upright and fills the destination, cropping any overflow.
    func drawImageCover(_ image: CGImage, in rect: CGRect) {
        let scale = max(rect.width / CGFloat(image.width), rect.height / CGFloat(image.height))
        saveGState()
        translateBy(x: rect.midX, y: rect.midY)
        scaleBy(x: scale, y: -scale)
        draw(image, in: CGRect(
            x: -CGFloat(image.width) / 2,
            y: -CGFloat(image.height) / 2,
            width: CGFloat(image.width),
            height: CGFloat(image.height)
        ))
        restoreGState()
    }
}
