package com.fundaro.zodiac.taurus.utils;

import com.fundaro.zodiac.taurus.service.impl.ImageTransformationService;
import com.fundaro.zodiac.taurus.utils.pdf.ConvertedImage;
import com.fundaro.zodiac.taurus.utils.pdf.PageArea;
import com.fundaro.zodiac.taurus.utils.pdf.PageEditRecipe;
import com.fundaro.zodiac.taurus.utils.pdf.PdfAnnotations;
import com.fundaro.zodiac.taurus.utils.pdf.PdfCropRegion;
import com.fundaro.zodiac.taurus.utils.pdf.PdfPageTransform;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class ConverterTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void appliesPageTransformsAndLeavesOutTheExcludedPages() throws Exception {
        PdfAnnotations annotations = new PdfAnnotations();
        annotations.setExcludedPages(List.of(2));
        PdfPageTransform transform = new PdfPageTransform();
        transform.setPage(1);
        transform.setRotationQuarterTurns(1);
        transform.setGrayscale(true);
        annotations.setPageTransforms(List.of(transform));

        List<ConvertedImage> images = convert(annotations);

        assertThat(images).singleElement().satisfies(image -> {
            assertThat(image.page()).isZero();
            assertThat(Path.of(image.path()).getFileName()).hasToString("1.png");
        });
        BufferedImage firstPage = read(images.get(0));
        assertThat(firstPage.getHeight()).isGreaterThan(firstPage.getWidth());
        assertThat(firstPage.getColorModel().getNumColorComponents()).isEqualTo(1);
    }

    @Test
    void makesAnImageOfEveryZoneInTheirOrder() throws Exception {
        PdfAnnotations annotations = new PdfAnnotations();
        PdfPageTransform transform = new PdfPageTransform();
        transform.setPage(1);
        transform.setCrops(List.of(new PageEditRecipe.Crop(0, 0, 0.5, 1), new PageEditRecipe.Crop(0.5, 0, 0.5, 1)));
        annotations.setPageTransforms(List.of(transform));

        List<ConvertedImage> images = convert(annotations);

        assertThat(images).extracting(ConvertedImage::page).containsExactly(0, 0, 1);
        assertThat(images).extracting(image -> Path.of(image.path()).getFileName().toString()).containsExactly("1-1.png", "1-2.png", "2.png");
        assertThat(centerColor(images.get(0))).isEqualTo(Color.RED);
        assertThat(centerColor(images.get(1))).isEqualTo(Color.BLUE);
        assertThat(images).extracting(ConvertedImage::nameArea).containsExactly(
            new PageArea(0, 0, 0.1, 1),
            new PageArea(0.5, 0, 0.1, 1),
            new PageArea(0, 0, 0.2, 1)
        );
    }

    @Test
    void makesAnImageOfEveryZoneOfTheCropRegions() throws Exception {
        PdfAnnotations annotations = new PdfAnnotations();
        annotations.setCropRegions(List.of(region(0.5), region(0)));

        List<ConvertedImage> images = convert(annotations);

        assertThat(images).extracting(ConvertedImage::page).containsExactly(0, 0, 1);
        assertThat(centerColor(images.get(0))).isEqualTo(Color.BLUE);
        assertThat(centerColor(images.get(1))).isEqualTo(Color.RED);
    }

    @Test
    void placesTheNameStripOfATurnedZoneOnThePage() throws Exception {
        PdfAnnotations annotations = new PdfAnnotations();
        PdfPageTransform transform = new PdfPageTransform();
        transform.setPage(1);
        transform.setRotationQuarterTurns(1);
        transform.setCrops(List.of(new PageEditRecipe.Crop(0, 0, 1, 0.5)));
        annotations.setPageTransforms(List.of(transform));

        PageArea area = convert(annotations).get(0).nameArea();

        // Turned clockwise, the bottom of the page becomes the left of the image.
        assertThat(area.x()).isCloseTo(0, within(1e-9));
        assertThat(area.y()).isCloseTo(0.8, within(1e-9));
        assertThat(area.width()).isCloseTo(0.5, within(1e-9));
        assertThat(area.height()).isCloseTo(0.2, within(1e-9));
    }

    @Test
    void turnsAnAreaBackToThePage() {
        PageArea area = new PageArea(0.1, 0.2, 0.3, 0.4);

        assertThat(area.beforeTurns(0)).isEqualTo(area);
        assertClose(area.beforeTurns(1), new PageArea(0.2, 0.6, 0.4, 0.3));
        assertClose(area.beforeTurns(2), new PageArea(0.6, 0.4, 0.3, 0.4));
        assertClose(area.beforeTurns(4), area);
        assertClose(area.beforeTurns(-1).beforeTurns(1), area);
    }

    private static void assertClose(PageArea actual, PageArea expected) {
        assertThat(new double[] { actual.x(), actual.y(), actual.width(), actual.height() })
            .containsExactly(new double[] { expected.x(), expected.y(), expected.width(), expected.height() }, within(1e-9));
    }

    private List<ConvertedImage> convert(PdfAnnotations annotations) throws Exception {
        return Converter.pdfToImage(pdfWithTwoLandscapePages(), "score.pdf", temporaryDirectory.toString(), annotations, new ImageTransformationService());
    }

    private static PdfCropRegion region(double x) {
        PdfCropRegion region = new PdfCropRegion();
        region.setPage(1);
        region.setX(x);
        region.setWidth(0.5);
        region.setHeight(1);
        return region;
    }

    private static BufferedImage read(ConvertedImage image) throws Exception {
        return ImageIO.read(Path.of(image.path()).toFile());
    }

    private static Color centerColor(ConvertedImage image) throws Exception {
        BufferedImage read = read(image);
        return new Color(read.getRGB(read.getWidth() / 2, read.getHeight() / 2));
    }

    /** Two landscape pages, red on the left half and blue on the right half. */
    private static byte[] pdfWithTwoLandscapePages() throws Exception {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            for (int pageIndex = 0; pageIndex < 2; pageIndex++) {
                PDPage page = new PDPage(new PDRectangle(100, 50));
                document.addPage(page);
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    content.setNonStrokingColor(Color.RED);
                    content.addRect(0, 0, 50, 50);
                    content.fill();
                    content.setNonStrokingColor(Color.BLUE);
                    content.addRect(50, 0, 50, 50);
                    content.fill();
                }
            }
            document.save(output);
            return output.toByteArray();
        }
    }
}
