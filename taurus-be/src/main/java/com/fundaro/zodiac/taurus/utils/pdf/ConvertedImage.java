package com.fundaro.zodiac.taurus.utils.pdf;

/**
 * An image of a converted PDF, in reading order: a zone cut from a page, or the whole page.
 *
 * @param page     index of the PDF page the image comes from, from 0
 * @param path     the PNG file
 * @param nameArea the left strip of the image on the page, in fractions of the page: there the selectable text of a
 *                 digital PDF names the instrument
 */
public record ConvertedImage(int page, String path, PageArea nameArea) {}
