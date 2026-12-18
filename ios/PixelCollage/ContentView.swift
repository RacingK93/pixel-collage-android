import Photos
import PhotosUI
import SwiftUI

@MainActor
final class CollageModel: ObservableObject {
    @Published var photos: [CollagePhoto] = []
    @Published var columns = 2
    @Published var busy = false
    @Published var progress = ""
    @Published var message: String?
    @Published var exportedFile: URL?

    func importPhotos(_ items: [PhotosPickerItem]) async {
        guard !busy else { return }
        busy = true
        defer { busy = false; progress = "" }
        var identifiers = Set(photos.compactMap(\.assetIdentifier))
        var failures = 0
        for (index, item) in items.enumerated() {
            if let identifier = item.itemIdentifier, identifiers.contains(identifier) { continue }
            progress = "正在添加 \(index + 1)/\(items.count)"
            do {
                guard let data = try await item.loadTransferable(type: Data.self) else {
                    throw CollageError.unreadablePhoto
                }
                let identifier = item.itemIdentifier
                let photo = try await Task.detached(priority: .userInitiated) {
                    try CollageImages.importPhoto(data: data, assetIdentifier: identifier)
                }.value
                photos.append(photo)
                if let identifier { identifiers.insert(identifier) }
            } catch {
                failures += 1
            }
        }
        if failures > 0 { message = "\(failures) 张照片无法读取，可重新选择。" }
    }

    func clear() {
        guard !busy else { return }
        for photo in photos { try? FileManager.default.removeItem(at: photo.file) }
        photos.removeAll()
    }

    func export(_ mode: ExportMode) async {
        guard !photos.isEmpty, !busy else { return }
        let selection = photos
        let gridColumns = columns
        busy = true
        progress = "正在生成图片…"
        defer { busy = false; progress = "" }
        do {
            let file = try await Task.detached(priority: .userInitiated) {
                try CollageImages.export(photos: selection, columns: gridColumns, mode: mode)
            }.value
            if let previous = exportedFile { try? FileManager.default.removeItem(at: previous) }
            exportedFile = file
            let status = await PHPhotoLibrary.requestAuthorization(for: .addOnly)
            if status == .authorized || status == .limited {
                do {
                    try await PHPhotoLibrary.shared().performChanges {
                        PHAssetChangeRequest.creationRequestForAssetFromImage(atFileURL: file)
                    }
                    message = "已保存到照片相册。"
                } catch {
                    message = "图片已生成，可通过「分享导出图片」保存。"
                }
            } else {
                message = "图片已生成，可通过「分享导出图片」保存。"
            }
        } catch {
            message = error.localizedDescription
        }
    }
}

struct ContentView: View {
    @StateObject private var model = CollageModel()
    @State private var pickerItems: [PhotosPickerItem] = []
    private let accent = Color(red: 0.85, green: 0.98, blue: 0.51)
    private let background = Color(red: 0.08, green: 0.10, blue: 0.09)
    private let panel = Color(red: 0.12, green: 0.15, blue: 0.13)

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 22) {
                header
                selection
                preview
                layoutControls
                exportControls
            }
            .padding(20)
        }
        .background(background.ignoresSafeArea())
        .onChange(of: pickerItems) { items in
            guard !items.isEmpty else { return }
            pickerItems = []
            Task { await model.importPhotos(items) }
        }
        .alert("全像拼图", isPresented: Binding(
            get: { model.message != nil },
            set: { if !$0 { model.message = nil } }
        )) {
            Button("确定", role: .cancel) { model.message = nil }
        } message: {
            Text(model.message ?? "")
        }
    }

    private var header: some View {
        VStack(alignment: .leading, spacing: 7) {
            Text("全像拼图")
                .font(.system(size: 34, weight: .bold))
            Text("完整照片 · 宫格拼接 · 高清导出")
                .font(.subheadline)
                .foregroundStyle(.secondary)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private var selection: some View {
        VStack(spacing: 12) {
            PhotosPicker(
                selection: $pickerItems, maxSelectionCount: nil,
                selectionBehavior: .ordered, matching: .images,
                preferredItemEncoding: .current
            ) {
                Label("添加相册图片", systemImage: "plus")
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 16)
                    .background(accent, in: RoundedRectangle(cornerRadius: 14))
                    .foregroundStyle(.black)
                    .font(.headline)
            }
            .disabled(model.busy)
            HStack {
                Text(model.photos.isEmpty ? "尚未选择图片" : "已选择 \(model.photos.count) 张图片")
                    .foregroundStyle(.secondary)
                Spacer()
                Button("清空") { model.clear() }
                    .tint(accent)
                    .disabled(model.photos.isEmpty || model.busy)
            }
            .font(.subheadline)
        }
    }

    private var preview: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("预览画布")
                .font(.subheadline)
                .foregroundStyle(.secondary)
            if model.photos.isEmpty {
                VStack(spacing: 12) {
                    Image(systemName: "square.grid.2x2")
                        .font(.system(size: 38, weight: .light))
                    Text("添加图片后预览拼图")
                        .font(.subheadline)
                }
                .foregroundStyle(.secondary)
                .frame(maxWidth: .infinity, minHeight: 230)
                .background(panel, in: RoundedRectangle(cornerRadius: 18))
            } else {
                let maxWidth = model.photos.map(\.width).max() ?? 1
                let maxHeight = model.photos.map(\.height).max() ?? 1
                let aspect = CGFloat(maxWidth) / CGFloat(maxHeight)
                LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 0), count: model.columns), spacing: 0) {
                    ForEach(model.photos) { photo in
                        Color.white
                            .aspectRatio(aspect, contentMode: .fit)
                            .overlay {
                                Image(uiImage: photo.preview)
                                    .resizable()
                                    .scaledToFit()
                            }
                            .clipped()
                    }
                    let emptyCount = (model.columns - model.photos.count % model.columns) % model.columns
                    ForEach(0..<emptyCount, id: \.self) { _ in
                        Color.white.aspectRatio(aspect, contentMode: .fit)
                    }
                }
                .background(.white)
                .clipShape(RoundedRectangle(cornerRadius: 12))
            }
        }
    }

    private var layoutControls: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("宫格布局")
                .font(.subheadline)
                .foregroundStyle(.secondary)
            Stepper(value: $model.columns, in: 1...6) {
                Text("\(model.columns) 列 × 自动行数")
                    .font(.headline)
            }
            .tint(accent)
            .disabled(model.busy)
            Text("每张照片保持原始比例与方向，空余区域留白。")
                .font(.caption)
                .foregroundStyle(.secondary)
        }
    }

    private var exportControls: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("导出")
                .font(.subheadline)
                .foregroundStyle(.secondary)
            exportButton("导出高清 PNG", mode: .png, primary: true)
            exportButton("导出平衡 JPG（更小）", mode: .jpg, primary: false)
            if model.busy {
                HStack(spacing: 10) {
                    ProgressView().tint(accent)
                    Text(model.progress).font(.footnote)
                }
            }
            if let file = model.exportedFile, !model.busy {
                ShareLink(item: file) {
                    Label("分享导出图片", systemImage: "square.and.arrow.up")
                        .frame(maxWidth: .infinity)
                        .padding(12)
                }
                .tint(accent)
            }
        }
    }

    private func exportButton(_ label: String, mode: ExportMode, primary: Bool) -> some View {
        Button {
            Task { await model.export(mode) }
        } label: {
            Text(label)
                .font(.headline)
                .frame(maxWidth: .infinity)
                .padding(.vertical, 16)
                .foregroundStyle(primary ? Color.black : Color.white)
                .background(primary ? accent : panel, in: RoundedRectangle(cornerRadius: 14))
                .opacity(model.photos.isEmpty || model.busy ? 0.5 : 1)
        }
        .disabled(model.photos.isEmpty || model.busy)
    }
}
