package com.fundaro.zodiac.taurus.utils.pdf;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import org.apache.pdfbox.cos.COSObject;
import org.apache.pdfbox.cos.COSObjectKey;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.graphics.color.PDDeviceRGB;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.junit.jupiter.api.Test;

class RenderOnceResourceCacheTest {

    @Test
    void keepsNoImageAndStillKeepsTheSharedResources() throws Exception {
        RenderOnceResourceCache cache = new RenderOnceResourceCache();
        COSObject image = new COSObject(null, new COSObjectKey(1, 0));
        COSObject colorSpace = new COSObject(null, new COSObjectKey(2, 0));

        try (PDDocument document = new PDDocument()) {
            PDImageXObject scan = LosslessFactory.createFromImage(document, new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB));
            cache.put(image, scan);
        }
        cache.put(colorSpace, PDDeviceRGB.INSTANCE);

        assertThat(cache.getXObject(image)).isNull();
        assertThat(cache.getColorSpace(colorSpace)).isSameAs(PDDeviceRGB.INSTANCE);
    }
}
