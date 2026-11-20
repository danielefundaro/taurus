package com.fundaro.zodiac.taurus.utils;

import com.fundaro.zodiac.taurus.utils.pdf.ConvertedImage;
import com.fundaro.zodiac.taurus.utils.pdf.PageArea;
import com.fundaro.zodiac.taurus.utils.pdf.PageEditRecipe;
import com.fundaro.zodiac.taurus.utils.pdf.PageImageTransformer;
import com.fundaro.zodiac.taurus.utils.pdf.PdfAnnotations;
import com.fundaro.zodiac.taurus.utils.pdf.PdfCropRegion;
import com.fundaro.zodiac.taurus.utils.pdf.PdfPageTransform;
import com.fundaro.zodiac.taurus.utils.pdf.PdfStructureAnalyzer;
import com.fundaro.zodiac.taurus.utils.pdf.RenderOnceResourceCache;
import org.apache.logging.log4j.util.Strings;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.tools.imageio.ImageIOUtil;
import org.jspecify.annotations.NonNull;

import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.*;
import java.util.stream.Collectors;

public final class Converter {

    private Converter() {
    }

    public static String camelCaseToKebabCase(@NonNull String value) {
        return value.replaceAll("([a-z])([A-Z])", "$1-$2").toLowerCase();
    }

    public static String camelCaseToSnakeCase(@NonNull String value) {
        return value.replaceAll("([a-z])([A-Z])", "$1_$2").toLowerCase();
    }

    public static String tenantConcatSnakeCase(@NonNull String tenantCode, @NonNull String value) {
        String normalizedTenant = tenantCode.replaceAll(" ", "").toLowerCase();
        return Arrays.stream(new String[]{normalizedTenant, value})
            .filter(Strings::isNotBlank)
            .collect(Collectors.joining("_"));
    }

    /**
     * Converte il PDF in PNG, nell'ordine di lettura: un'immagine per ogni zona ritagliata di una pagina,
     * nell'ordine delle zone, oppure una per la pagina intera. Le pagine escluse non producono immagini.
     * Le pagine con una ricetta di trasformazione vengono affidate al {@code transformer} fornito dal
     * chiamante: la pipeline di trasformazione appartiene al livello di servizio e non viene costruita qui.
     */
    public static List<ConvertedImage> pdfToImage(
        byte[] content,
        String filename,
        String destinationPath,
        PdfAnnotations annotations,
        PageImageTransformer transformer
    ) throws IOException {
        int dpi = 300;
        List<ConvertedImage> files = new ArrayList<>();
        String normalizedFilename = filename.replace(" ", "_");
        Set<Integer> excludedPages = annotations != null && annotations.getExcludedPages() != null
            ? new HashSet<>(annotations.getExcludedPages())
            : Set.of();
        Map<Integer, List<PdfCropRegion>> cropMap = new HashMap<>();
        if (annotations != null && annotations.getCropRegions() != null) {
            annotations.getCropRegions().forEach(crop ->
                cropMap.computeIfAbsent(crop.getPage(), ignored -> new ArrayList<>()).add(crop)
            );
        }
        Map<Integer, PdfPageTransform> transformMap = annotations != null && annotations.getPageTransforms() != null
            ? annotations.getPageTransforms().stream().collect(Collectors.toMap(PdfPageTransform::getPage, transform -> transform, (first, ignored) -> first))
            : Map.of();

        Path destination = Path.of(destinationPath, normalizedFilename);
        Files.createDirectories(destination);
        try (PDDocument document = Loader.loadPDF(content)) {
            document.setResourceCache(new RenderOnceResourceCache());
            PDFRenderer renderer = new PDFRenderer(document);
            for (int page = 0; page < document.getNumberOfPages(); page++) {
                int pageNumber = page + 1;
                if (excludedPages.contains(pageNumber)) continue;
                BufferedImage image;
                try {
                    image = renderer.renderImageWithDPI(page, dpi, ImageType.RGB);
                } catch (RuntimeException exception) {
                    throw new IOException("PDF rendering failed for page " + pageNumber, exception);
                }
                List<BufferedImage> images;
                List<PageArea> zones;
                int quarterTurns = 0;
                PdfPageTransform transform = transformMap.get(pageNumber);
                List<PdfCropRegion> crops = cropMap.getOrDefault(pageNumber, List.of());
                if (transform != null) {
                    PageEditRecipe recipe = transform.toRecipe();
                    images = transformer.transformRendered(image, recipe);
                    zones = recipe.crops().stream().map(crop -> new PageArea(crop.x(), crop.y(), crop.width(), crop.height())).toList();
                    quarterTurns = recipe.rotationQuarterTurns();
                } else if (!crops.isEmpty()) {
                    BufferedImage rendered = image;
                    images = crops.stream().map(crop -> applyCrop(rendered, crop)).toList();
                    zones = crops.stream().map(crop -> new PageArea(crop.getX(), crop.getY(), crop.getWidth(), crop.getHeight())).toList();
                } else {
                    images = List.of(image);
                    zones = List.of();
                }
                for (int index = 0; index < images.size(); index++) {
                    String name = images.size() == 1 ? pageNumber + ".png" : pageNumber + "-" + (index + 1) + ".png";
                    String target = destination.resolve(name).toString();
                    ImageIOUtil.writeImage(images.get(index), target, dpi);
                    // The zone is drawn on the turned page; the fine deskew is ignored, the strip is wide enough.
                    PageArea zone = index < zones.size() ? zones.get(index) : PageArea.WHOLE;
                    files.add(new ConvertedImage(page, target, zone.leftStrip(PdfStructureAnalyzer.NAME_STRIP).beforeTurns(quarterTurns)));
                }
            }
        }
        return files;
    }

    private static BufferedImage applyCrop(BufferedImage image, PdfCropRegion crop) {
        int x = clamp((int) (crop.getX() * image.getWidth()), 0, image.getWidth() - 1);
        int y = clamp((int) (crop.getY() * image.getHeight()), 0, image.getHeight() - 1);
        int width = clamp((int) (crop.getWidth() * image.getWidth()), 1, image.getWidth() - x);
        int height = clamp((int) (crop.getHeight() * image.getHeight()), 1, image.getHeight() - y);
        return image.getSubimage(x, y, width, height);
    }

    private static int clamp(int value, int minimum, int maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    public static byte[] objectToBytes(Object value) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (ObjectOutputStream objects = new ObjectOutputStream(output)) {
            objects.writeObject(value);
            return output.toByteArray();
        }
    }

    public static Object bytesToObject(byte[] bytes) throws IOException, ClassNotFoundException {
        try (InputStream input = new ByteArrayInputStream(bytes); ObjectInputStream objects = new ObjectInputStream(input)) {
            return objects.readObject();
        }
    }

    public static String imageEncodeBase64(String filePath) throws IOException {
        return Base64.getEncoder().encodeToString(Files.readAllBytes(Path.of(filePath)));
    }
}
