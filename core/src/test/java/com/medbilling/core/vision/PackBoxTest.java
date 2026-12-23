package com.medbilling.core.vision;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import org.junit.jupiter.api.Test;

class PackBoxTest {
    @Test
    void theBoxIsInTheMiddleAndAThirdWiderThanTall() {
        assertThat(PackBox.in(1280, 720)).isEqualTo(new Rectangle(352, 144, 576, 432));
        assertThat(PackBox.in(640, 480)).isEqualTo(new Rectangle(128, 96, 384, 288));
    }

    @Test
    void theBoxNeverReachesPastThePicture() {
        assertThat(PackBox.in(300, 600)).isEqualTo(new Rectangle(0, 120, 300, 360));
        assertThat(PackBox.in(1, 1)).isEqualTo(new Rectangle(0, 0, 1, 1));
    }

    @Test
    void onlyWhatIsInsideTheBoxIsKept() {
        BufferedImage picture = new BufferedImage(640, 480, BufferedImage.TYPE_INT_RGB);
        picture.setRGB(128, 96, Color.RED.getRGB());              // the box's top-left corner
        picture.setRGB(127, 96, Color.BLUE.getRGB());             // just outside it
        BufferedImage inside = PackBox.crop(picture);
        assertThat(inside.getWidth()).isEqualTo(384);
        assertThat(inside.getHeight()).isEqualTo(288);
        assertThat(inside.getRGB(0, 0)).isEqualTo(Color.RED.getRGB());
        picture.setRGB(128, 96, Color.GREEN.getRGB());
        assertThat(inside.getRGB(0, 0)).as("a copy, not a view").isEqualTo(Color.RED.getRGB());
    }
}
