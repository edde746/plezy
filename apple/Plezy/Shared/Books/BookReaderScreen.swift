import SwiftUI
import ImageIO
import PlezyKit

/// The shared reader owns the document, preferences and progress. Native views page and draw its contents.
struct BookReaderScreen: View {
    @State private var model: StoreModel<BookReaderStore, BookReaderState>?
    @State private var images = BookPageImages()
    @State private var picker = false
    @State private var controls = true

    init(app: AppModel, route: RouteBookReader) {
        _model = State(initialValue: StoreModel(app.session.bookReader(route: route)) { $0.state })
    }

    var body: some View {
        if let model {
            let state = model.state.state
            let store = model.store
            Group {
                if let error = state.error {
                    ErrorStateView(message: error, onRetry: error == T.shared.books.unsupported ? nil : { store.retry() })
                } else if state.count == 0 {
                    LoadingStateView()
                } else {
                    VStack(spacing: 0) {
                        BookPager(state: state, store: store, images: images)
                            .id("\(state.step)-\(state.rightToLeft)")
                            #if !os(tvOS)
                            .onTapGesture { controls.toggle() }
                            #endif
                        if controls {
                            if state.saveFailed { Text(T.shared.books.saveError).font(.caption) }
                            toolbar(state, store)
                        }
                    }
                    .appSheet(isPresented: $picker, id: "reader.pages") {
                        pagePicker(state, store)
                    }
                }
            }
            .background(Palette.background)
            .accessibilityIdentifier("bookReader")
            #if !os(tvOS)
            .pageTitle(state.title)
            #endif
            .task { await model.state.observe() }
            .task(id: state.pdfPath) {
                guard let path = state.pdfPath else { return }
                let count = await Task.detached {
                    CGPDFDocument(URL(fileURLWithPath: path) as CFURL)?.numberOfPages ?? 0
                }.value
                if !Task.isCancelled { store.pdfOpened(count: Int32(clamping: count)) }
            }
            .onDisappear { store.flush() }
        }
    }

    private func pagePicker(_ state: BookReaderState, _ store: BookReaderStore) -> some View {
        let text = state.format == .epub
        let title = text ? T.shared.books.contents : T.shared.books.browsePages
        let close = SheetAction(title: T.shared.common.close, id: "reader.pages.close") { picker = false }
        let columns = [text ? GridItem(.flexible()) : GridItem(.adaptive(minimum: 104))]
        return SheetPage(id: "reader.pages", title: title, close: close) {
            ScrollViewReader { proxy in
                ScrollView {
                    LazyVGrid(columns: columns, spacing: 12) {
                        ForEach(0..<Int(state.count), id: \.self) { page in
                            Button {
                                store.settled(page: Int32(page))
                                picker = false
                            } label: {
                                VStack {
                                    if !text {
                                        BookImage(store: store, index: Int32(page), pdf: state.pdfPath, images: images, thumbnail: true)
                                            .aspectRatio(0.7, contentMode: .fit)
                                    }
                                    HStack {
                                        Text(String(page + 1)).monospacedDigit()
                                        if text {
                                            Text(store.pageName(index: Int32(page))).lineLimit(1)
                                            Spacer()
                                        }
                                        if page == Int(state.page) { Image(systemName: "checkmark") }
                                    }
                                }
                            }
                            .buttonProminence(page == Int(state.page) ? .primary : .secondary)
                            .id(page)
                        }
                    }
                    .padding()
                }
                .onAppear { proxy.scrollTo(Int(state.page), anchor: .center) }
            }
        }
    }

    private func toolbar(_ state: BookReaderState, _ store: BookReaderStore) -> some View {
        let t = T.shared.books
        let first = state.page / state.step * state.step
        let delta = state.rightToLeft ? -state.step : state.step
        return HStack {
            IconButton(systemImage: "chevron.left", label: state.rightToLeft ? t.next : t.previous,
                       id: "reader.left", enabled: (0..<state.count).contains(first - delta)) {
                store.settled(page: first - delta)
            }
            Button { picker = true } label: {
                Text(state.position).font(.callout).monospacedDigit().lineLimit(1)
            }
            .pillButtonStyle()
            IconButton(systemImage: "chevron.right", label: state.rightToLeft ? t.previous : t.next,
                       id: "reader.right", enabled: (0..<state.count).contains(first + delta)) {
                store.settled(page: first + delta)
            }
            Menu {
                if state.format == .epub {
                    Toggle(t.serif, isOn: Binding(get: { state.serif }, set: { _ in store.toggleSerif() }))
                    Button(t.textSize, systemImage: "plus") { store.resize(size: state.textSize + 1) }
                    Button(t.textSize, systemImage: "minus") { store.resize(size: state.textSize - 1) }
                } else {
                    Toggle(t.spread, isOn: Binding(get: { state.spread }, set: { _ in store.toggleSpread() }))
                    if state.format == .cbz {
                        Toggle(t.rtl, isOn: Binding(get: { state.rightToLeft }, set: { _ in store.toggleDirection() }))
                    }
                }
            } label: {
                Image(systemName: "slider.horizontal.3").roundGlassLabel(menu: true)
            }
            .roundGlassControl(menu: true)
            .accessibilityLabel(T.shared.common.settings)
        }
        .padding()
    }
}

private struct BookPager: View {
    let state: BookReaderState
    let store: BookReaderStore
    let images: BookPageImages
    @State private var position: Int?

    var body: some View {
        let step = Int(state.step)
        let current = Int(state.page) / step
        let count = (Int(state.count) + step - 1) / step
        #if os(tvOS)
        spread(current * step)
            .id(current)
        #else
        ScrollView(.horizontal) {
            LazyHStack(spacing: 0) {
                ForEach(0..<count, id: \.self) { index in
                    spread(index * step).containerRelativeFrame(.horizontal)
                }
            }.scrollTargetLayout()
        }
        .scrollTargetBehavior(.paging)
        .scrollIndicators(.hidden)
        .scrollPosition(id: $position, anchor: .center)
        .environment(\.layoutDirection, state.rightToLeft ? .rightToLeft : .leftToRight)
        .onChange(of: current, initial: true) { _, page in position = page }
        .onChange(of: position) { _, index in
            if let index, index != current { store.settled(page: Int32(index * step)) }
        }
        #endif
    }

    @ViewBuilder private func spread(_ start: Int) -> some View {
        if state.format == .epub {
            BookChapter(store: store, state: state, index: Int32(start))
        } else {
            HStack(spacing: 0) {
                ForEach(0..<Int(state.step), id: \.self) { offset in
                    if start + offset < Int(state.count) {
                        BookImage(store: store, index: Int32(start + offset), pdf: state.pdfPath, images: images)
                            .frame(maxWidth: .infinity, maxHeight: .infinity)
                    } else {
                        Color.clear
                    }
                }
            }
        }
    }
}

private struct BookChapter: View {
    let store: BookReaderStore
    let state: BookReaderState
    let index: Int32
    @State private var blocks: [BookBlock]?

    var body: some View {
        Group {
            if let blocks, !blocks.isEmpty {
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: 16) {
                        ForEach(blocks.indices, id: \.self) { number in
                            let block = blocks[number]
                            if let image = block.image {
                                BookImage(store: store, index: index, illustration: image)
                            } else {
                                Text(block.text)
                                    .font(.system(size: CGFloat(state.textSize) + (block.heading ? 6 : 0),
                                                  weight: block.heading ? .bold : .regular, design: state.serif ? .serif : .default))
                                    .lineSpacing(6)
                            }
                        }
                    }
                    .frame(maxWidth: 740, alignment: .leading)
                    .padding()
                }
            } else if blocks != nil {
                Text(T.shared.books.pageError)
            } else {
                LoadingStateView()
            }
        }
        .task(id: index) {
            let result = try? await Self.read(UncheckedBox(store), index)
            if !Task.isCancelled { blocks = result?.value ?? [] }
        }
    }

    nonisolated private static func read(_ store: UncheckedBox<BookReaderStore>, _ index: Int32) async throws -> UncheckedBox<[BookBlock]> {
        UncheckedBox(try await store.value.chapter(index: index) ?? [])
    }
}

/// Scoped to a single reader. Browsing thumbnails leaves the larger pages available for a swipe.
@MainActor
private final class BookPageImages {
    let pages = NSCache<NSNumber, CGImage>()
    let thumbnails = NSCache<NSNumber, CGImage>()

    init() {
        pages.countLimit = 12
        pages.totalCostLimit = 20 * 1024 * 1024
        thumbnails.countLimit = 48
        thumbnails.totalCostLimit = 4 * 1024 * 1024
    }

    func insert(_ image: CGImage, at index: Int32, thumbnail: Bool) {
        let cache = thumbnail ? thumbnails : pages
        cache.setObject(image, forKey: NSNumber(value: index), cost: image.bytesPerRow * image.height)
    }
}

private struct BookImage: View {
    let store: BookReaderStore
    let index: Int32
    let pdf: String?
    let illustration: String?
    let images: BookPageImages?
    let thumbnail: Bool
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.reducedEffects) private var reducedEffects
    @State private var page: CGImage?
    @State private var failed = false
    @State private var attempt = 0

    init(store: BookReaderStore, index: Int32, pdf: String? = nil, illustration: String? = nil,
         images: BookPageImages? = nil, thumbnail: Bool = false) {
        self.store = store
        self.index = index
        self.pdf = pdf
        self.illustration = illustration
        self.images = images
        self.thumbnail = thumbnail
        let key = NSNumber(value: index)
        let cached = images?.pages.object(forKey: key) ?? (thumbnail ? images?.thumbnails.object(forKey: key) : nil)
        _page = State(initialValue: cached)
    }

    var body: some View {
        let preview = images?.thumbnails.object(forKey: NSNumber(value: index))
        Group {
            if let page {
                Image(decorative: page, scale: 1).resizable().scaledToFit().transition(.opacity)
            } else if thumbnail {
                ArtworkPlaceholder(kind: .book)
            } else if failed {
                IconButton(systemImage: "arrow.clockwise", label: T.shared.nav.retry, id: "reader.retry") { attempt += 1 }
            } else if let preview {
                Image(decorative: preview, scale: 1).resizable().scaledToFit()
            } else {
                ProgressView()
            }
        }
        .task(id: attempt) {
            guard page == nil else { return }
            failed = false
            let result = try? await Self.render(UncheckedBox(store), index, pdf, illustration, thumbnail ? 240 : 2304)
            guard !Task.isCancelled else { return }
            guard let result else {
                failed = true
                return
            }
            images?.insert(result, at: index, thumbnail: thumbnail)
            let fade = !reduceMotion && !reducedEffects && preview == nil
            withAnimation(fade ? .easeOut(duration: 0.15) : nil) { page = result }
        }
    }

    nonisolated private static func render(
        _ store: UncheckedBox<BookReaderStore>, _ index: Int32, _ pdf: String?, _ illustration: String?, _ pixels: Int
    ) async throws -> CGImage? {
        if let pdf {
            guard let document = CGPDFDocument(URL(fileURLWithPath: pdf) as CFURL),
                  let page = document.page(at: Int(index) + 1) else { return nil }
            let box = page.getBoxRect(.cropBox)
            guard box.width.isFinite, box.height.isFinite, box.width > 0, box.height > 0 else { return nil }
            let scale = CGFloat(pixels) / max(1, max(box.width, box.height))
            let rect = CGRect(x: 0, y: 0, width: box.width * scale, height: box.height * scale)
            guard let context = CGContext(data: nil, width: Int(rect.width), height: Int(rect.height), bitsPerComponent: 8,
                                          bytesPerRow: 0, space: CGColorSpaceCreateDeviceRGB(),
                                          bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue) else { return nil }
            context.setFillColor(gray: 1, alpha: 1)
            context.fill(rect)
            context.concatenate(page.getDrawingTransform(.cropBox, rect: rect, rotate: 0, preserveAspectRatio: true))
            context.drawPDFPage(page)
            return context.makeImage()
        }
        let bytes: KotlinByteArray?
        if let illustration { bytes = try await store.value.illustration(path: illustration) }
        else { bytes = try await store.value.image(index: index) }
        guard let bytes, let source = CGImageSourceCreateWithData(bytes.data as CFData, nil) else { return nil }
        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceThumbnailMaxPixelSize: pixels, kCGImageSourceShouldCacheImmediately: true,
        ]
        return CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary)
    }
}
