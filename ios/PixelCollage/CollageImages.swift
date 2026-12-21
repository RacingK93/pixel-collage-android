import Foundation
import ImageIO
import UIKit
import UniformTypeIdentifiers

struct CollagePhoto: Identifiable {
    let id = UUID()
    let assetIdentifier: String?
    let file: URL
    let width: Int
    let height: Int
    let preview: UIImage
}

struct CollageLayout {
    let preferredWidth: CGFloat
    let heightRatio: CGFloat
    private let cells: [CGRect]

    init(photos: [CollagePhoto], columns: Int) {
        var widestRow: CGFloat = 0
        var top: CGFloat = 0
        var cells: [CGRect] = []
        for start in stride(from: 0, to: photos.count, by: columns) {
            let end = min(start + columns, photos.count)
            let row = photos[start..<end]
            let aspectSum = row.reduce(CGFloat.zero) { sum, photo in
                sum + CGFloat(photo.width) / CGFloat(photo.height)
            }
            let tallest = row.map(\.height).max() ?? 1
            widestRow = max(widestRow, CGFloat(tallest) * aspectSum)
            let bottom = top + 1 / aspectSum
            var left: CGFloat = 0
            for index in start..<end {
                let photo = photos[index]
                let right = index == end - 1 ? 1
                    : left + CGFloat(photo.width) / CGFloat(photo.height) / aspectSum
                cells.append(CGRect(x: left, y: top, width: right - left, height: bottom - top))
                left = right
            }
            top = bottom
        }
        self.preferredWidth = widestRow
        self.heightRatio = top
        self.cells = cells
    }

    func exportSize(maxEdge: Int, pixelBudget: Double) -> CGSize {
        let width = min(preferredWidth, CGFloat(maxEdge) / max(1, heightRatio),
                        sqrt(CGFloat(pixelBudget) / heightRatio))
        return CGSize(width: max(1, width.rounded()), height: max(1, (width * heightRatio).rounded()))
    }

    func cell(_ index: Int, in size: CGSize, pixelAligned: Bool) -> CGRect {
        let normalized = cells[index]
        let left = normalized.minX * size.width
        let right = normalized.maxX * size.width
        let top = normalized.minY / heightRatio * size.height
        let bottom = normalized.maxY / heightRatio * size.height
        if pixelAligned {
            return CGRect(x: left.rounded(), y: top.rounded(),
                          width: right.rounded() - left.rounded(),
                          height: bottom.rounded() - top.rounded())
        }
        return CGRect(x: left, y: top, width: right - left, height: bottom - top)
    }
}

enum ExportMode {
    case png
    case jpg

    var maxEdge: Int { self == .png ? 12_000 : 6_000 }
    var fileExtension: String { self == .png ? "png" : "jpg" }
    var type: UTType { self == .png ? .png : .jpeg }
}

enum CollageError: LocalizedError {
    case unreadablePhoto
    case emptySelection
    case cannotWriteImage
    case canvasTooSmall

    var errorDescription: String? {
        switch self {
        case .unreadablePhoto: return "无法读取照片，请重新选择。"
        case .emptySelection: return "请先添加照片。"
        case .cannotWriteImage: return "无法生成图片，请稍后重试。"
        case .canvasTooSmall: return "图片数量或长宽比超出当前画布容量。"
        }
    }
}

enum CollageImages {
    static func importPhoto(data: Data, assetIdentifier: String?) throws -> CollagePhoto {
        let file = FileManager.default.temporaryDirectory
            .appendingPathComponent(UUID().uuidString)
        try data.write(to: file, options: .atomic)
        do {
            let source = try imageSource(file)
            let size = try orientedSize(source)
            let preview = try thumbnail(source, maxEdge: 420)
            return CollagePhoto(
                assetIdentifier: assetIdentifier, file: file,
                width: size.width, height: size.height,
                preview: UIImage(cgImage: preview)
            )
        } catch {
            try? FileManager.default.removeItem(at: file)
            throw error
        }
    }

    static func export(photos: [CollagePhoto], columns: Int, mode: ExportMode) throws -> URL {
        guard !photos.isEmpty else { throw CollageError.emptySelection }
        let layout = CollageLayout(photos: photos, columns: columns)

        // Keep the rendered bitmap within a practical memory budget for iPhone.
        // Orientation-aware source thumbnails are decoded individually.
        let memory = ProcessInfo.processInfo.physicalMemory
        let pixelBudget: Double = min(
            mode == .png ? 48_000_000 : 24_000_000,
            Double(memory) / 160
        )
        let canvasSize = layout.exportSize(maxEdge: mode.maxEdge, pixelBudget: pixelBudget)
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        format.preferredRange = .standard
        let renderer = UIGraphicsImageRenderer(size: canvasSize, format: format)

        var decodingError: Error?
        let result = renderer.image { context in
            UIColor.white.setFill()
            context.fill(CGRect(origin: .zero, size: canvasSize))
            context.cgContext.interpolationQuality = .high
            context.cgContext.setShouldAntialias(false)

            for (index, photo) in photos.enumerated() {
                autoreleasepool {
                    guard decodingError == nil else { return }
                    do {
                        let rect = layout.cell(index, in: canvasSize, pixelAligned: true)
                        guard !rect.isEmpty else { throw CollageError.canvasTooSmall }
                        let source = try imageSource(photo.file)
                        let image = try thumbnail(source, maxEdge: Int(ceil(max(rect.width, rect.height))))
                        UIImage(cgImage: image).draw(in: rect)
                    } catch {
                        decodingError = error
                    }
                }
            }
        }
        if let decodingError { throw decodingError }
        guard let image = result.cgImage else { throw CollageError.cannotWriteImage }
        let file = FileManager.default.temporaryDirectory.appendingPathComponent(
            "PixelCollage_\(UUID().uuidString).\(mode.fileExtension)"
        )
        guard let destination = CGImageDestinationCreateWithURL(
            file as CFURL, mode.type.identifier as CFString, 1, nil
        ) else { throw CollageError.cannotWriteImage }
        let options: [CFString: Any] = mode == .jpg
            ? [kCGImageDestinationLossyCompressionQuality: 0.88]
            : [:]
        CGImageDestinationAddImage(destination, image, options as CFDictionary)
        guard CGImageDestinationFinalize(destination) else {
            try? FileManager.default.removeItem(at: file)
            throw CollageError.cannotWriteImage
        }
        return file
    }

    private static func imageSource(_ file: URL) throws -> CGImageSource {
        guard let source = CGImageSourceCreateWithURL(
            file as CFURL, [kCGImageSourceShouldCache: false] as CFDictionary
        ) else { throw CollageError.unreadablePhoto }
        return source
    }

    private static func orientedSize(_ source: CGImageSource) throws -> (width: Int, height: Int) {
        guard let properties = CGImageSourceCopyPropertiesAtIndex(source, 0, nil) as? [CFString: Any],
              let width = (properties[kCGImagePropertyPixelWidth] as? NSNumber)?.intValue,
              let height = (properties[kCGImagePropertyPixelHeight] as? NSNumber)?.intValue,
              width > 0, height > 0
        else { throw CollageError.unreadablePhoto }
        let orientation = (properties[kCGImagePropertyOrientation] as? NSNumber)?.intValue ?? 1
        return (5...8).contains(orientation) ? (height, width) : (width, height)
    }

    private static func thumbnail(_ source: CGImageSource, maxEdge: Int) throws -> CGImage {
        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceThumbnailMaxPixelSize: max(1, maxEdge),
            kCGImageSourceShouldCacheImmediately: true
        ]
        guard let image = CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary)
        else { throw CollageError.unreadablePhoto }
        return image
    }
}
