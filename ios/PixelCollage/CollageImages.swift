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

    var errorDescription: String? {
        switch self {
        case .unreadablePhoto: return "无法读取照片，请重新选择。"
        case .emptySelection: return "请先添加照片。"
        case .cannotWriteImage: return "无法生成图片，请稍后重试。"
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
        let rows = (photos.count + columns - 1) / columns
        let maxWidth = photos.map(\.width).max() ?? 1
        let maxHeight = photos.map(\.height).max() ?? 1
        let fullWidth = Double(maxWidth) * Double(columns)
        let fullHeight = Double(maxHeight) * Double(rows)

        // Keep the rendered bitmap within a practical memory budget for iPhone.
        // Orientation-aware source thumbnails are decoded individually.
        let memory = ProcessInfo.processInfo.physicalMemory
        let pixelBudget: Double = min(
            mode == .png ? 48_000_000 : 24_000_000,
            Double(memory) / 160
        )
        let scale = min(
            1,
            Double(mode.maxEdge) / max(fullWidth, fullHeight),
            sqrt(pixelBudget / (fullWidth * fullHeight))
        )
        let cellWidth = max(1, Int(Double(maxWidth) * scale))
        let cellHeight = max(1, Int(Double(maxHeight) * scale))
        let canvasSize = CGSize(width: cellWidth * columns, height: cellHeight * rows)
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

            for (index, photo) in photos.enumerated() {
                autoreleasepool {
                    guard decodingError == nil else { return }
                    do {
                        let source = try imageSource(photo.file)
                        let ratio = min(
                            Double(cellWidth) / Double(photo.width),
                            Double(cellHeight) / Double(photo.height)
                        )
                        let width = max(1, CGFloat(Double(photo.width) * ratio))
                        let height = max(1, CGFloat(Double(photo.height) * ratio))
                        let image = try thumbnail(source, maxEdge: Int(ceil(max(width, height))))
                        let left = CGFloat((index % columns) * cellWidth)
                        let top = CGFloat((index / columns) * cellHeight)
                        let rect = CGRect(
                            x: left + (CGFloat(cellWidth) - width) / 2,
                            y: top + (CGFloat(cellHeight) - height) / 2,
                            width: width, height: height
                        )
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
