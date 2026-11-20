package com.fundaro.zodiac.taurus.service.impl;

import tools.jackson.databind.ObjectMapper;
import com.fundaro.zodiac.taurus.config.ApplicationProperties;
import com.fundaro.zodiac.taurus.domain.instrumentsuggestion.InstrumentSuggestionSource;
import com.fundaro.zodiac.taurus.service.InstrumentsService;
import com.fundaro.zodiac.taurus.service.MediaService;
import com.fundaro.zodiac.taurus.service.dto.ChildrenEntitiesDTO;
import com.fundaro.zodiac.taurus.service.dto.InstrumentsDTO;
import com.fundaro.zodiac.taurus.service.dto.MediaDTO;
import com.fundaro.zodiac.taurus.service.dto.SheetsMusicDTO;
import com.fundaro.zodiac.taurus.service.dto.TracksDTO;
import com.fundaro.zodiac.taurus.service.instrumentsuggestion.InstrumentNameRecognizer;
import com.fundaro.zodiac.taurus.service.instrumentsuggestion.InstrumentSuggestionDraft;
import com.fundaro.zodiac.taurus.service.scoreplayback.FakeOmrServer;
import com.fundaro.zodiac.taurus.service.scoreplayback.omr.OmrClient;
import com.fundaro.zodiac.taurus.service.scoreplayback.omr.OmrDtos.TextLine;
import com.fundaro.zodiac.taurus.utils.pdf.ConvertedImage;
import com.fundaro.zodiac.taurus.utils.pdf.PageArea;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.domain.PageImpl;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PdfProcessingServiceTest {

    private static final String TEXT = "/v1/text-recognitions";

    @TempDir
    Path folder;

    private final FakeOmrServer omr = start();
    private final ApplicationProperties properties = new ApplicationProperties();
    private final MediaService mediaService = mock(MediaService.class);
    private final InstrumentsService instrumentsService = mock(InstrumentsService.class);
    private final TracksDTO track = new TracksDTO();

    @BeforeEach
    void setUp() throws Exception {
        properties.getOmr().setUrl(omr.url());
        properties.getOmr().setApiKey("service-key-0123456789");
        AtomicLong ids = new AtomicLong();
        when(mediaService.store(any(), anyString(), anyString(), anyString(), any())).thenAnswer(invocation -> {
            MediaDTO media = new MediaDTO();
            media.setId(ids.incrementAndGet());
            media.setName(invocation.getArgument(1));
            return media;
        });
        when(instrumentsService.findEntitiesByCriteria(any(), any(), any())).thenReturn(
            new PageImpl<>(List.of(instrument(1L, "Clarinetto"), instrument(2L, "Tromba"), instrument(3L, "Flauto")))
        );
        track.setName("brano");
    }

    @AfterEach
    void stopOmr() {
        omr.close();
    }

    @Test
    void suggestsTheInstrumentsReadInTheLeftMarginAndInTheTopBand() throws IOException {
        omr.answer(TEXT, 200, "application/json", pages(
            List.of(line("Clarinetto 1° in Sib", 0.95, 0.05, 0.5, 0.2, 0.02)),
            List.of(line("Tromba in Sib", 0.97, 0.45, 0.05, 0.2, 0.02))
        ));

        List<SheetsMusicDTO> sheets = service().buildSheets(pdf(2, "Clarinetto", "Tromba"), images(2), track, null);

        assertThat(sheets).extracting(this::instruments).containsExactly(List.of("Clarinetto"), List.of("Tromba"));
        assertThat(sheets).allSatisfy(sheet -> assertThat(sheet.getNeedsReview()).isTrue());
        assertThat(omr.received()).singleElement().satisfies(received -> {
            String body = new String(received.body(), StandardCharsets.ISO_8859_1);
            assertThat(body).contains("filename=\"page-1.png\"", "filename=\"page-2.png\"").doesNotContain("brano");
        });
    }

    @Test
    void ignoresTheLinesOutsideTheZoneOrUnderTheMinimumConfidence() throws IOException {
        omr.answer(TEXT, 200, "application/json", pages(
            List.of(line("Flauto", 0.99, 0.4, 0.8, 0.1, 0.02), line("Tromba", 0.3, 0.05, 0.1, 0.1, 0.02))
        ));

        List<SheetsMusicDTO> sheets = service().buildSheets(pdf(1), images(1), track, null);

        assertThat(sheets).singleElement().satisfies(sheet -> {
            assertThat(sheet.getInstruments()).isNullOrEmpty();
            assertThat(sheet.getNeedsReview()).isNotEqualTo(Boolean.TRUE);
        });
    }

    @Test
    void doesNotReadThePagesWhenThePdfHasUsefulText() throws IOException {
        List<SheetsMusicDTO> sheets = service().buildSheets(pdfWithMarginText("Flauto"), images(1), track, null);

        assertThat(sheets).extracting(this::instruments).containsExactly(List.of("Flauto"));
        assertThat(omr.received()).isEmpty();
    }

    @Test
    void sendsOnlyTheUpperBandOfEveryImage() throws IOException {
        omr.answer(TEXT, 200, "application/json", pages(List.of(), List.of()));
        List<ConvertedImage> images = images(2);
        byte[] first = PdfProcessingService.upperBand(Path.of(images.get(0).path()), 0.25);
        byte[] second = PdfProcessingService.upperBand(Path.of(images.get(1).path()), 0.25);

        service().buildSheets(pdf(2), images, track, null);

        assertThat(ImageIO.read(new ByteArrayInputStream(first)).getHeight()).isEqualTo(8);
        assertThat(omr.received()).singleElement().satisfies(received -> {
            assertThat(contains(received.body(), first)).isTrue();
            assertThat(contains(received.body(), second)).isTrue();
        });
    }

    @Test
    void splitsTheScannedImagesInRequestsWithinTheLimits() throws IOException {
        properties.getPdfProcessing().getOcr().setPagesPerRequest(2);
        List<Map<String, Object>> clarinet = List.of(line("Clarinetto", 0.9, 0.05, 0.1, 0.1, 0.02));
        omr.answer(TEXT, 200, "application/json", pages(clarinet, clarinet));

        List<SheetsMusicDTO> sheets = service().buildSheets(pdf(5, "1", "2", "3", "4", "5"), images(5), track, null);

        assertThat(omr.received()).hasSize(3);
        assertThat(sheets).singleElement().satisfies(sheet -> {
            assertThat(instruments(sheet)).containsExactly("Clarinetto");
            assertThat(media(sheet)).hasSize(5);
        });
    }

    @Test
    void goesOnWithTheNextRequestsWhenTheServiceRefusesAnImage() throws IOException {
        properties.getPdfProcessing().getOcr().setPagesPerRequest(1);
        omr.answer(TEXT, 422, "application/json", "{\"code\":\"unreadableImage\"}");

        List<SheetsMusicDTO> sheets = service().buildSheets(pdf(2, "1", "2"), images(2), track, null);

        assertThat(omr.received()).hasSize(2);
        assertThat(sheets).singleElement().satisfies(sheet -> assertThat(media(sheet)).containsExactly("brano-page-0.png", "brano-page-1.png"));
    }

    @Test
    void makesAPartForEveryInstrumentAndSortsTheImagesInto() throws IOException {
        omr.answer(TEXT, 200, "application/json", pages(
            List.of(line("Clarinetto", 0.9, 0.05, 0.1, 0.1, 0.02)),
            List.of(line("Tromba", 0.9, 0.05, 0.1, 0.1, 0.02)),
            List.of(),
            List.of(line("Clarinetto", 0.9, 0.05, 0.1, 0.1, 0.02))
        ));

        List<SheetsMusicDTO> sheets = service().buildSheets(pdf(4), images(4), track, null);

        assertThat(sheets).extracting(this::instruments).containsExactly(List.of("Clarinetto"), List.of("Tromba"));
        assertThat(sheets).extracting(this::media).containsExactly(
            List.of("brano-page-0.png", "brano-page-3.png"),
            List.of("brano-page-1.png", "brano-page-2.png")
        );
        assertThat(sheets).extracting(SheetsMusicDTO::getOrder).containsExactly(1L, 2L);
    }

    @Test
    void keepsTheFirstImagesWithoutInstrumentInAPartOfTheirOwn() throws IOException {
        omr.answer(TEXT, 200, "application/json", pages(List.of(), List.of(line("Tromba", 0.9, 0.05, 0.1, 0.1, 0.02)), List.of()));

        List<SheetsMusicDTO> sheets = service().buildSheets(pdf(3), images(3), track, null);

        assertThat(sheets).extracting(this::instruments).containsExactly(List.of(), List.of("Tromba"));
        assertThat(sheets).extracting(this::media).containsExactly(List.of("brano-page-0.png"), List.of("brano-page-1.png", "brano-page-2.png"));
        assertThat(sheets.get(0).getNeedsReview()).isNotEqualTo(Boolean.TRUE);
    }

    @Test
    void keepsApartTheVoicesOfTheSameInstrument() throws IOException {
        omr.answer(TEXT, 200, "application/json", pages(
            List.of(line("Clarinetto 1°", 0.9, 0.05, 0.1, 0.1, 0.02)),
            List.of(line("Clarinetto 2°", 0.9, 0.05, 0.1, 0.1, 0.02)),
            List.of(line("Clarinetto I", 0.9, 0.05, 0.1, 0.1, 0.02))
        ));

        List<SheetsMusicDTO> sheets = service().buildSheets(pdf(3), images(3), track, null);

        assertThat(sheets).extracting(this::instruments).containsExactly(List.of("Clarinetto"), List.of("Clarinetto"));
        assertThat(sheets).extracting(this::media).containsExactly(List.of("brano-page-0.png", "brano-page-2.png"), List.of("brano-page-1.png"));
    }

    @Test
    void namesTheInstrumentFromTheBookmarkWhenTheImageDoesNot() throws IOException {
        omr.answer(TEXT, 200, "application/json", pages(List.of(), List.of(), List.of()));

        List<SheetsMusicDTO> sheets = service().buildSheets(pdf(3, "Flauto", "Tromba"), images(3), track, null);

        assertThat(omr.received()).hasSize(1);
        assertThat(sheets).extracting(this::instruments).containsExactly(List.of("Flauto"), List.of("Tromba"));
        assertThat(sheets).extracting(SheetsMusicDTO::getDescription).containsExactly("Flauto", "Tromba");
        assertThat(sheets).extracting(this::media).containsExactly(List.of("brano-page-0.png"), List.of("brano-page-1.png", "brano-page-2.png"));
    }

    @Test
    void readsTheTextOfEveryZoneOfADigitalPage() throws IOException {
        List<ConvertedImage> images = images(2);
        // The two halves of the page, side by side: the left strip of each one.
        images.set(0, new ConvertedImage(0, images.get(0).path(), new PageArea(0, 0, 0.1, 1)));
        images.set(1, new ConvertedImage(0, images.get(1).path(), new PageArea(0.5, 0, 0.1, 1)));

        List<SheetsMusicDTO> sheets = service().buildSheets(pdfWithTexts("Flauto", "Tromba"), images, track, null);

        assertThat(omr.received()).isEmpty();
        assertThat(sheets).extracting(this::instruments).containsExactly(List.of("Flauto"), List.of("Tromba"));
        assertThat(sheets).allSatisfy(sheet -> assertThat(sheet.getInstrumentSuggestions()).isNull());
    }

    @Test
    void readsNothingWhenTheReadingIsDisabled() throws IOException {
        properties.getPdfProcessing().getOcr().setEnabled(false);

        assertNoSuggestions(service().buildSheets(pdf(1), images(1), track, null));
        assertThat(omr.received()).isEmpty();
    }

    @Test
    void readsNothingWithoutTheService() throws IOException {
        properties.getOmr().setUrl("");

        assertNoSuggestions(service().buildSheets(pdf(1), images(1), track, null));
        assertThat(omr.received()).isEmpty();
    }

    @Test
    void completesWithoutSuggestionsWhenTheServiceIsNotReachable() throws IOException {
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            closedPort = socket.getLocalPort();
        }
        properties.getOmr().setUrl("http://127.0.0.1:" + closedPort);

        assertNoSuggestions(service().buildSheets(pdf(1), images(1), track, null));
    }

    @ParameterizedTest
    @ValueSource(ints = { 401, 404, 500, 503 })
    void stopsReadingWhenTheServiceIsNotAvailable(int status) throws IOException {
        properties.getPdfProcessing().getOcr().setPagesPerRequest(1);
        if (status != 404) omr.answer(TEXT, status, "application/json", "{\"code\":\"busy\"}");

        assertNoSuggestions(service().buildSheets(pdf(2, "1", "2"), images(2), track, null));
        assertThat(omr.received()).hasSize(1);
    }

    @Test
    void completesWithoutSuggestionsWhenTheServiceIsTooSlow() throws IOException {
        properties.getPdfProcessing().getOcr().setTimeout(Duration.ofSeconds(1));
        omr.answerAfter(Duration.ofSeconds(3), TEXT, 200, "application/json", pages(List.of(line("Clarinetto", 0.9, 0.05, 0.1, 0.1, 0.02))));
        long started = System.nanoTime();

        assertNoSuggestions(service().buildSheets(pdf(1), images(1), track, null));
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(3));
    }

    @Test
    void theReadZoneIsTheLeftMarginOrTheTopBand() {
        assertThat(PdfProcessingService.inReadZone(new TextLine("a", 1, 0.0, 0.5, 0.38, 0.02), 1)).isTrue();
        assertThat(PdfProcessingService.inReadZone(new TextLine("a", 1, 0.0, 0.5, 0.42, 0.02), 1)).isFalse();
        assertThat(PdfProcessingService.inReadZone(new TextLine("a", 1, 0.8, 0.13, 0.1, 0.02), 1)).isTrue();
        assertThat(PdfProcessingService.inReadZone(new TextLine("a", 1, 0.8, 0.15, 0.1, 0.02), 1)).isFalse();
    }

    @Test
    void theTopOfTheImageIsMeasuredOnTheWholeImageAlsoWhenOnlyItsUpperBandIsRead() {
        // With a quarter of the height sent, the top 15% of the image is the top 60% of the band.
        assertThat(PdfProcessingService.inReadZone(new TextLine("a", 1, 0.5, 0.5, 0.1, 0.02), 0.25)).isTrue();
        assertThat(PdfProcessingService.inReadZone(new TextLine("a", 1, 0.5, 0.6, 0.1, 0.02), 0.25)).isFalse();
    }

    @Test
    void keepsTheNamesTheTenantDoesNotHave() throws IOException {
        List<SheetsMusicDTO> sheets = service().buildSheets(pdfWithMarginText("Clarinetto basso"), images(1), track, null);

        assertThat(sheets).singleElement().satisfies(sheet -> {
            assertThat(sheet.getInstruments()).isNullOrEmpty();
            assertThat(sheet.getNeedsReview()).isNotEqualTo(Boolean.TRUE);
            assertThat(sheet.getInstrumentSuggestions()).containsExactly(
                new InstrumentSuggestionDraft("Clarinetto basso", "Clarinetto basso", "clarinetto basso", "clarinetto basso", InstrumentSuggestionSource.PDF_TEXT)
            );
        });
    }

    @Test
    void readsTheNamesToAddOnTheScannedPages() throws IOException {
        omr.answer(TEXT, 200, "application/json", pages(List.of(line("SAX TENORE 2°", 0.9, 0.05, 0.1, 0.1, 0.02), line("Tromba", 0.9, 0.05, 0.2, 0.1, 0.02))));

        List<SheetsMusicDTO> sheets = service().buildSheets(pdf(1), images(1), track, null);

        assertThat(sheets).singleElement().satisfies(sheet -> {
            assertThat(instruments(sheet)).containsExactly("Tromba");
            assertThat(sheet.getNeedsReview()).isTrue();
            assertThat(sheet.getInstrumentSuggestions()).containsExactly(
                new InstrumentSuggestionDraft("SAX TENORE 2°", "Sax tenore", "sax tenore", "sax tenore", InstrumentSuggestionSource.OCR)
            );
        });
    }

    @Test
    void dropsTheChoiceWhenOneOfItsInstrumentsIsAssigned() {
        InstrumentNameRecognizer recognizer = new InstrumentNameRecognizer(List.of(instrument(1L, "Clarinetto 1°"), instrument(2L, "Clarinetto 2°")));
        SheetsMusicDTO part = new SheetsMusicDTO();

        PdfProcessingService.recognize(List.of("Clarinetto in Sib", "Clarinetto 1° in Sib"), recognizer, InstrumentSuggestionSource.PDF_TEXT, part);

        assertThat(instruments(part)).containsExactly("Clarinetto 1°");
        assertThat(part.getInstrumentSuggestions()).isNull();
    }

    private PdfProcessingService service() {
        return new PdfProcessingService(mediaService, instrumentsService, new OmrClient(properties, new ObjectMapper()), properties);
    }

    private List<String> media(SheetsMusicDTO sheet) {
        return sheet.getMedia().stream().sorted(Comparator.comparing(ChildrenEntitiesDTO::getOrder)).map(ChildrenEntitiesDTO::getName).toList();
    }

    private List<String> instruments(SheetsMusicDTO sheet) {
        return sheet.getInstruments() == null ? List.of() : sheet.getInstruments().stream().map(ChildrenEntitiesDTO::getName).sorted().toList();
    }

    private static void assertNoSuggestions(List<SheetsMusicDTO> sheets) {
        assertThat(sheets).isNotEmpty().allSatisfy(sheet -> {
            assertThat(sheet.getInstruments()).isNullOrEmpty();
            assertThat(sheet.getNeedsReview()).isNotEqualTo(Boolean.TRUE);
        });
    }

    /** Images of the first pages, of different sizes so that each one can be found in a request. */
    private List<ConvertedImage> images(int count) throws IOException {
        List<ConvertedImage> images = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Path path = folder.resolve("page-" + i + ".png");
            BufferedImage image = new BufferedImage(20 + i * 7, 30, BufferedImage.TYPE_BYTE_GRAY);
            ImageIO.write(image, "png", path.toFile());
            images.add(new ConvertedImage(i, path.toString(), PageArea.WHOLE.leftStrip(0.2)));
        }
        return images;
    }

    /** A PDF without text; with titles, one part per title starting on consecutive pages. */
    private static byte[] pdf(int pages, String... titles) throws IOException {
        try (PDDocument document = new PDDocument()) {
            for (int i = 0; i < pages; i++) document.addPage(new PDPage());
            if (titles.length > 0) {
                PDDocumentOutline outline = new PDDocumentOutline();
                for (int i = 0; i < titles.length; i++) {
                    PDPageFitDestination destination = new PDPageFitDestination();
                    destination.setPage(document.getPage(i));
                    PDOutlineItem item = new PDOutlineItem();
                    item.setTitle(titles[i]);
                    item.setDestination(destination);
                    outline.addLast(item);
                }
                document.getDocumentCatalog().setDocumentOutline(outline);
            }
            return save(document);
        }
    }

    /** A digital page with a name at the left of each half. */
    private static byte[] pdfWithTexts(String left, String right) throws IOException {
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            document.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                for (Object[] text : new Object[][] { { left, 20f }, { right, page.getMediaBox().getWidth() / 2 + 10 } }) {
                    content.beginText();
                    content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 10);
                    content.newLineAtOffset((float) text[1], 700);
                    content.showText((String) text[0]);
                    content.endText();
                }
            }
            return save(document);
        }
    }

    private static byte[] pdfWithMarginText(String text) throws IOException {
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            document.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.beginText();
                content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                content.newLineAtOffset(20, 700);
                content.showText(text);
                content.endText();
            }
            return save(document);
        }
    }

    private static byte[] save(PDDocument document) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        document.save(output);
        return output.toByteArray();
    }

    @SafeVarargs
    private static String pages(List<Map<String, Object>>... pages) {
        List<String> entries = new ArrayList<>();
        for (int i = 0; i < pages.length; i++) {
            String lines = pages[i].stream().map(PdfProcessingServiceTest::json).collect(Collectors.joining(","));
            entries.add("{\"page\":" + (i + 1) + ",\"lines\":[" + lines + "]}");
        }
        return "{\"engine\":\"RAPIDOCR\",\"version\":\"3.10.0\",\"durationMillis\":1,\"pages\":[" + String.join(",", entries) + "]}";
    }

    private static Map<String, Object> line(String text, double confidence, double x, double y, double width, double height) {
        return Map.of("text", text, "confidence", confidence, "x", x, "y", y, "width", width, "height", height);
    }

    private static String json(Map<String, Object> line) {
        return new ObjectMapper().writeValueAsString(line);
    }

    private static boolean contains(byte[] body, byte[] part) {
        outer:
        for (int i = 0; i <= body.length - part.length; i++) {
            for (int j = 0; j < part.length; j++) {
                if (body[i + j] != part[j]) continue outer;
            }
            return true;
        }
        return false;
    }

    private static InstrumentsDTO instrument(long id, String name) {
        InstrumentsDTO instrument = new InstrumentsDTO();
        instrument.setId(id);
        instrument.setName(name);
        return instrument;
    }

    private static FakeOmrServer start() {
        try {
            return new FakeOmrServer();
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
