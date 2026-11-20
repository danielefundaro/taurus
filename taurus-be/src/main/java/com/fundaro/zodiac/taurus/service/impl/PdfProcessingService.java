package com.fundaro.zodiac.taurus.service.impl;

import com.fundaro.zodiac.taurus.config.ApplicationProperties;
import com.fundaro.zodiac.taurus.config.ApplicationProperties.OcrProperties;
import com.fundaro.zodiac.taurus.domain.criteria.InstrumentsCriteria;
import com.fundaro.zodiac.taurus.domain.instrumentsuggestion.InstrumentSuggestionSource;
import com.fundaro.zodiac.taurus.service.InstrumentsService;
import com.fundaro.zodiac.taurus.service.MediaService;
import com.fundaro.zodiac.taurus.service.dto.ChildrenEntitiesDTO;
import com.fundaro.zodiac.taurus.service.dto.InstrumentsDTO;
import com.fundaro.zodiac.taurus.service.dto.MediaDTO;
import com.fundaro.zodiac.taurus.service.dto.SheetsMusicDTO;
import com.fundaro.zodiac.taurus.service.dto.TracksDTO;
import com.fundaro.zodiac.taurus.service.instrumentsuggestion.InstrumentNameRecognizer;
import com.fundaro.zodiac.taurus.service.instrumentsuggestion.InstrumentNames;
import com.fundaro.zodiac.taurus.service.instrumentsuggestion.InstrumentSuggestionDraft;
import com.fundaro.zodiac.taurus.service.scoreplayback.omr.OmrClient;
import com.fundaro.zodiac.taurus.service.scoreplayback.omr.OmrDtos.PageImage;
import com.fundaro.zodiac.taurus.service.scoreplayback.omr.OmrDtos.TextLine;
import com.fundaro.zodiac.taurus.service.scoreplayback.omr.OmrDtos.TextPage;
import com.fundaro.zodiac.taurus.service.scoreplayback.omr.OmrDtos.TextRecognitionResponse;
import com.fundaro.zodiac.taurus.service.scoreplayback.omr.OmrException;
import com.fundaro.zodiac.taurus.utils.pdf.ConvertedImage;
import com.fundaro.zodiac.taurus.utils.pdf.PageGroup;
import com.fundaro.zodiac.taurus.utils.pdf.PdfStructureAnalyzer;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Pageable;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

@Service
public class PdfProcessingService {

    /** A line read on a scanned image counts when its center falls in the left 20% of the image... */
    static final double LEFT_ZONE = 0.20;

    /** ...or in the top 15% of the image, where band parts write the name of the instrument. */
    static final double TOP_ZONE = 0.15;

    /** Largest body of a text reading request, with a margin under the 25 MB accepted by the OMR service. */
    static final long MAX_REQUEST_BYTES = 20L * 1024 * 1024;

    private static final Logger log = LoggerFactory.getLogger(PdfProcessingService.class);

    private final MediaService mediaService;
    private final InstrumentsService instrumentsService;
    private final OmrClient omrClient;
    private final ApplicationProperties applicationProperties;

    public PdfProcessingService(
        MediaService mediaService,
        InstrumentsService instrumentsService,
        OmrClient omrClient,
        ApplicationProperties applicationProperties
    ) {
        this.mediaService = mediaService;
        this.instrumentsService = instrumentsService;
        this.omrClient = omrClient;
        this.applicationProperties = applicationProperties;
    }

    /**
     * Sorts the images of a PDF, in reading order, into parts by instrument. The instrument of every image is looked for
     * in the selectable text of its left strip (Level 1), then in the upper band of the image read by the OMR service
     * (Level 2, optional), then in the title of the bookmark covering its page. The images naming the same instruments
     * become the pages of one part, in the order of the first one; an image naming none follows the image before it, and
     * the first images naming none make a part of their own. The names read become tenant instruments, with
     * needsReview=true, or names to add ({@link SheetsMusicDTO#getInstrumentSuggestions()}); the title of the bookmark of
     * the first image of a part becomes its description.
     */
    public List<SheetsMusicDTO> buildSheets(
        byte[] pdfBytes,
        List<ConvertedImage> images,
        TracksDTO track,
        AbstractAuthenticationToken token
    ) {
        if (images.isEmpty()) return List.of();

        List<PageGroup> groups = List.of();
        List<List<String>> candidates = new ArrayList<>(Collections.nCopies(images.size(), List.<String>of()));
        try (PDDocument doc = Loader.loadPDF(pdfBytes)) {
            groups = PdfStructureAnalyzer.analyzePageGroups(doc);
            for (int i = 0; i < images.size(); i++) {
                ConvertedImage image = images.get(i);
                candidates.set(i, parseCandidateLines(PdfStructureAnalyzer.extractText(doc, image.page(), image.nameArea())));
            }
        } catch (IOException e) {
            log.error("Failed to analyze the PDF, its images are read as scanned: {}", e.getMessage());
        }

        List<InstrumentSuggestionSource> sources = new ArrayList<>(Collections.nCopies(images.size(), InstrumentSuggestionSource.PDF_TEXT));
        List<Integer> scanned = new ArrayList<>();
        for (int i = 0; i < images.size(); i++) {
            if (candidates.get(i).isEmpty()) scanned.add(i);
        }
        List<List<String>> read = readScannedPages(scanned.stream().map(i -> Path.of(images.get(i).path())).toList());
        for (int i = 0; i < scanned.size(); i++) {
            candidates.set(scanned.get(i), read.get(i));
            sources.set(scanned.get(i), InstrumentSuggestionSource.OCR);
        }

        InstrumentNameRecognizer recognizer = new InstrumentNameRecognizer(loadAllInstruments(token));
        Map<String, Part> byInstruments = new LinkedHashMap<>();
        List<Part> parts = new ArrayList<>();
        Part current = null;
        for (int i = 0; i < images.size(); i++) {
            String title = titleOf(groups, images.get(i).page());
            Reading reading = Reading.of(candidates.get(i), sources.get(i), recognizer);
            if (reading.instruments().isEmpty() && title != null) {
                reading = Reading.of(parseCandidateLines(title), InstrumentSuggestionSource.PDF_TEXT, recognizer);
            }
            if (!reading.instruments().isEmpty()) {
                Reading named = reading;
                current = byInstruments.computeIfAbsent(named.instruments(), ignored -> add(parts, new Part(named, title, new ArrayList<>())));
            } else if (current == null) {
                current = add(parts, new Part(null, title, new ArrayList<>()));
            }
            current.images().add(images.get(i));
        }

        List<SheetsMusicDTO> result = new ArrayList<>();
        long scoreOrder = 0L;
        for (Part part : parts) {
            Set<ChildrenEntitiesDTO> media = buildMediaSet(part.images(), track, token);
            if (media.isEmpty()) continue;

            SheetsMusicDTO dto = new SheetsMusicDTO();
            dto.setOrder(++scoreOrder);
            dto.setDescription(part.title());
            dto.setMedia(media);
            if (part.reading() != null) recognize(part.reading().lines(), recognizer, part.reading().source(), dto);
            result.add(dto);
        }

        return result;
    }

    private static Part add(List<Part> parts, Part part) {
        parts.add(part);
        return part;
    }

    /** The title of the bookmark covering the page, or {@code null}. */
    private static String titleOf(List<PageGroup> groups, int page) {
        for (PageGroup group : groups) {
            if (page >= group.getFirstPage() && page <= group.getLastPage()) return group.getTitle();
        }
        return null;
    }

    /**
     * Assigns the tenant instruments named by the lines, marking the part to be reviewed, and keeps the names to add. A
     * name to add is dropped when one of the instruments it could be is already assigned to the part.
     */
    static void recognize(List<String> lines, InstrumentNameRecognizer recognizer, InstrumentSuggestionSource source, SheetsMusicDTO dto) {
        Map<Long, InstrumentsDTO> assigned = new LinkedHashMap<>();
        Map<String, InstrumentSuggestionDraft> suggestions = new LinkedHashMap<>();
        Map<String, InstrumentNameRecognizer.Suggested> suggested = new HashMap<>();
        for (String line : lines) {
            for (InstrumentNameRecognizer.Outcome outcome : recognizer.recognize(line)) {
                if (outcome instanceof InstrumentNameRecognizer.Assigned value) {
                    assigned.putIfAbsent(value.instrument().getId(), value.instrument());
                } else if (outcome instanceof InstrumentNameRecognizer.Suggested value && !suggestions.containsKey(value.normalizedName())) {
                    suggested.put(value.normalizedName(), value);
                    suggestions.put(
                        value.normalizedName(),
                        new InstrumentSuggestionDraft(InstrumentNames.truncated(line), value.proposedName(), value.normalizedName(), value.keyword(), source)
                    );
                }
            }
        }
        suggestions.values().removeIf(draft ->
            suggested.get(draft.normalizedName()).candidates().stream().anyMatch(candidate -> assigned.containsKey(candidate.getId()))
        );

        if (!assigned.isEmpty()) {
            Set<ChildrenEntitiesDTO> instruments = new LinkedHashSet<>();
            for (InstrumentsDTO instrument : assigned.values()) {
                ChildrenEntitiesDTO child = new ChildrenEntitiesDTO();
                child.setIndex(instrument.getId());
                child.setName(instrument.getName());
                child.setOrder((long) (instruments.size() + 1));
                instruments.add(child);
            }
            dto.setInstruments(instruments);
            dto.setNeedsReview(true);
        }
        if (!suggestions.isEmpty()) dto.setInstrumentSuggestions(List.copyOf(suggestions.values()));
    }

    /** The images that become a part; {@code reading} names its instruments, and is {@code null} for the first images naming none. */
    private record Part(Reading reading, String title, List<ConvertedImage> images) {}

    /**
     * What an image says about its instrument: the lines read, where they come from and the instruments they name, as a
     * key. The ordinals of the lines are in the key, so that "Clarinetto 1°" and "Clarinetto 2°" stay apart even when
     * the tenant has a single instrument for both.
     */
    private record Reading(List<String> lines, InstrumentSuggestionSource source, String instruments) {
        static Reading of(List<String> lines, InstrumentSuggestionSource source, InstrumentNameRecognizer recognizer) {
            Set<String> names = new TreeSet<>();
            for (String line : lines) {
                String ordinals = String.join(",", InstrumentNames.ordinals(line));
                for (InstrumentNameRecognizer.Outcome outcome : recognizer.recognize(line)) {
                    if (outcome instanceof InstrumentNameRecognizer.Assigned value) names.add("instrument " + value.instrument().getId() + " " + ordinals);
                    else if (outcome instanceof InstrumentNameRecognizer.Suggested value) names.add("name " + value.normalizedName() + " " + ordinals);
                }
            }
            return new Reading(lines, source, String.join("; ", names));
        }
    }

    /**
     * The candidate lines of each image, in the same order, read by the OMR service in requests within its limits: only
     * the upper band of every image is sent. An image that cannot be read gets no candidates. Without the service, the
     * next requests are not attempted.
     */
    private List<List<String>> readScannedPages(List<Path> pages) {
        List<List<String>> result = new ArrayList<>(Collections.nCopies(pages.size(), List.<String>of()));
        OcrProperties ocr = applicationProperties.getPdfProcessing().getOcr();
        if (pages.isEmpty() || !ocr.isEnabled() || !omrClient.isConfigured()) return result;

        RuntimeException failure = null;
        double band = topBand(ocr);
        for (List<Integer> batch : batches(pages, ocr.getPagesPerRequest(), band)) {
            try {
                read(pages, batch, ocr.getMinConfidence(), band, result);
            } catch (RuntimeException exception) {
                failure = exception;
                // The service is down, busy, slow or refuses the key: the other requests would fail the same way.
                if (!(exception instanceof OmrException omr) || omr.isUnavailable()) break;
            }
        }
        if (failure != null) {
            log.warn("Text reading of the scanned images not available ({}): they are sorted without their instruments", failure.getMessage());
        }
        return result;
    }

    /**
     * Indexes of the images grouped in requests of at most {@code pagesPerRequest} images and {@link #MAX_REQUEST_BYTES},
     * estimated from the files and the band sent.
     */
    private static List<List<Integer>> batches(List<Path> pages, int pagesPerRequest, double band) {
        List<List<Integer>> batches = new ArrayList<>();
        List<Integer> current = new ArrayList<>();
        long bytes = 0;
        for (int i = 0; i < pages.size(); i++) {
            long size = (long) Math.ceil(sizeOf(pages.get(i)) * band);
            if (!current.isEmpty() && (current.size() >= pagesPerRequest || bytes + size > MAX_REQUEST_BYTES)) {
                batches.add(current);
                current = new ArrayList<>();
                bytes = 0;
            }
            current.add(i);
            bytes += size;
        }
        if (!current.isEmpty()) batches.add(current);
        return batches;
    }

    private static long sizeOf(Path page) {
        try {
            return Files.size(page);
        } catch (IOException e) {
            return 0;
        }
    }

    private void read(List<Path> pages, List<Integer> batch, double minConfidence, double band, List<List<String>> result) {
        List<Integer> sent = new ArrayList<>();
        List<PageImage> images = new ArrayList<>();
        for (int index : batch) {
            try {
                // Generic names: the service gets the images only, never the file, the track or the tenant.
                images.add(new PageImage("page-" + (images.size() + 1) + ".png", "image/png", upperBand(pages.get(index), band)));
                sent.add(index);
            } catch (IOException e) {
                log.warn("Scanned image {} not readable: {}", pages.get(index).getFileName(), e.getMessage());
            }
        }
        if (images.isEmpty()) return;
        TextRecognitionResponse response = omrClient.readText(images);
        for (TextPage page : Objects.requireNonNullElse(response.pages(), List.<TextPage>of())) {
            int position = page.page() - 1;
            if (position < 0 || position >= sent.size()) continue;
            result.set(sent.get(position), candidateLines(page.lines(), minConfidence, band));
        }
    }

    /** The fraction of the height sent of every image; an invalid value sends the whole image. */
    private static double topBand(OcrProperties ocr) {
        double band = ocr.getTopBand();
        return band > 0 && band <= 1 ? band : 1;
    }

    /** The upper band of the image, {@code band} of its height, as a PNG; the file as it is when the band is the whole image. */
    static byte[] upperBand(Path page, double band) throws IOException {
        if (band >= 1) return Files.readAllBytes(page);
        BufferedImage image = ImageIO.read(page.toFile());
        if (image == null) throw new IOException("not an image");
        int height = Math.max(1, (int) Math.round(image.getHeight() * band));
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image.getSubimage(0, 0, image.getWidth(), Math.min(height, image.getHeight())), "png", output);
        return output.toByteArray();
    }

    /** The useful lines in the read zone with at least the minimum confidence. */
    private List<String> candidateLines(List<TextLine> lines, double minConfidence, double band) {
        if (lines == null) return List.of();
        String text = lines
            .stream()
            .filter(line -> line != null && line.text() != null)
            .filter(line -> line.confidence() >= minConfidence)
            .filter(line -> inReadZone(line, band))
            .map(TextLine::text)
            .collect(Collectors.joining("\n"));
        log.debug("OCR kept from {} lines: {}", lines.size(), text);
        return parseCandidateLines(text);
    }

    /** Whether a line read on the upper band of an image, {@code band} of its height, is in the read zone of the image. */
    static boolean inReadZone(TextLine line, double band) {
        return line.x() + line.width() / 2 <= LEFT_ZONE || (line.y() + line.height() / 2) * band <= TOP_ZONE;
    }

    private Set<ChildrenEntitiesDTO> buildMediaSet(List<ConvertedImage> images, TracksDTO track, AbstractAuthenticationToken token) {
        Set<ChildrenEntitiesDTO> mediaSet = new HashSet<>();
        long pageOrder = 1L;
        for (ConvertedImage image : images) {
            MediaDTO saved = saveMedia(image.path(), track, token);
            if (saved != null) {
                ChildrenEntitiesDTO child = new ChildrenEntitiesDTO();
                child.setIndex(saved.getId());
                child.setName(saved.getName());
                child.setOrder(pageOrder++);
                mediaSet.add(child);
            }
        }
        return mediaSet;
    }

    private MediaDTO saveMedia(String filePath, TracksDTO track, AbstractAuthenticationToken token) {
        try {
            Path path = Path.of(filePath);
            String originalFilename = track.getName() + "-" + path.getFileName();
            return mediaService.store(Files.readAllBytes(path), originalFilename, "image/png", "scores", token);
        } catch (Exception e) {
            log.error("Failed to save media for path {}: {}", filePath, e.getMessage());
            return null;
        }
    }

    private List<InstrumentsDTO> loadAllInstruments(AbstractAuthenticationToken token) {
        try {
            return instrumentsService
                .findEntitiesByCriteria(new InstrumentsCriteria(), Pageable.ofSize(1000), token)
                .getContent();
        } catch (Exception e) {
            log.warn("Could not load instruments for matching: {}", e.getMessage());
            return List.of();
        }
    }

    private List<String> parseCandidateLines(String text) {
        if (text == null || text.isBlank()) return List.of();
        return Arrays.stream(text.split("\\r?\\n"))
            .map(String::trim)
            .filter(line -> !line.isBlank())
            .filter(line -> line.length() >= 3)
            .filter(line -> !line.matches("^[\\d\\s.,;:]+$"))
            .filter(line -> !line.matches("^[IVXivx]+\\.?$"))
            .distinct()
            .collect(Collectors.toList());
    }
}
