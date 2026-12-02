package com.gaia3d.converter.kml;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@Tag("default")
class KmlReaderTest {
    @TempDir
    Path dir;

    private File write(String xml) throws IOException {
        Path file = Files.createTempFile(dir, "test", ".kml");
        Files.writeString(file, xml, StandardCharsets.UTF_8);
        return file.toFile();
    }

    private static final String MODEL = """
            <Model>
                <altitudeMode>relativeToGround</altitudeMode>
                <Location><longitude>127.5</longitude><latitude>37.25</latitude><altitude>12.5</altitude></Location>
                <Orientation><heading>90</heading><tilt>10</tilt><roll>-5</roll></Orientation>
                <Scale><x>2</x><y>3</y><z>4</z></Scale>
                <Link><href>models/house.dae</href></Link>
            </Model>""";

    @Test
    void readsAModelPlacemarkWithCommentsAndAnotherElementOrder() throws IOException {
        File file = write("""
                <?xml version="1.0" encoding="UTF-8"?>
                <kml xmlns="http://www.opengis.net/kml/2.2">
                <Document>
                    <name>a_bd001</name>
                    <Placemark>
                        <Model>
                            <Location>
                                <longitude>127.1723677</longitude><!-- kml:angle180 -->
                                <latitude>37.62033347</latitude><!-- kml:angle90 -->
                                <altitude>0</altitude>
                            </Location>
                            <altitudeMode>clampToGround</altitudeMode>
                            <Orientation><heading>0</heading><tilt>0</tilt><roll>0</roll></Orientation>
                            <Scale><x>1</x><y>1</y><z>1</z></Scale>
                            <Link><href> a1_101_01_d.dae </href></Link>
                        </Model>
                    </Placemark>
                </Document>
                </kml>""");
        List<TileTransformInfo> all = new KmlReader().readAll(file);
        assertEquals(1, all.size());
        TileTransformInfo info = all.get(0);
        assertEquals(127.1723677, info.getPosition().x, 1e-12);
        assertEquals(37.62033347, info.getPosition().y, 1e-12);
        assertEquals("clampToGround", info.getAltitudeMode());
        assertEquals("a1_101_01_d.dae", info.getHref());
        // the Document name is not the placemark name
        assertNull(info.getName());
    }

    @Test
    void readsEveryModelOfAPlacemarkWithItsExtendedDataAndABrokenEncoding() throws IOException {
        StringBuilder models = new StringBuilder();
        for (int i = 0; i < 3; i++) {
            models.append("""
                    <Model>
                        <altitudeMode>clampToGround</altitudeMode>
                        <Location><altitude>0.0</altitude><longitude>128.%d</longitude><latitude>37.5</latitude></Location>
                        <Orientation><heading>%d</heading><tilt>0</tilt><roll>0</roll></Orientation>
                        <Scale><x>0.9</x><y>0.9</y><z>0.9</z></Scale>
                        <Link><href>tree.dae</href></Link>
                    </Model>""".formatted(i, i * 100));
        }
        File file = write("""
                <?xml version="1.0" encoding="UTF - 8"?>
                <kml xmlns="http://www.opengis.net/kml/2.2">
                    <Document>
                        <Placemark name="test">
                            <name>Instance Optional0</name>
                            <description>Optional</description>
                            %s
                            <ExtendedData>
                                <Data name="Height"><value>3.0</value></Data>
                                <Data name="Type"><value>Tree 1</value></Data>
                            </ExtendedData>
                        </Placemark>
                    </Document>
                </kml>""".formatted(models));
        List<TileTransformInfo> all = new KmlReader().readAll(file);
        assertEquals(3, all.size());
        assertEquals(128.2, all.get(2).getPosition().x, 1e-12);
        assertEquals(200, all.get(2).getHeading());
        for (TileTransformInfo info : all) {
            assertEquals("Instance Optional0", info.getName());
            assertEquals(0.9, info.getScaleX(), 1e-12);
            assertEquals("3.0", info.getProperties().get("Height"));
            assertEquals("Tree 1", info.getProperties().get("Type"));
            assertEquals("Optional", info.getProperties().get("description"));
        }
    }

    @Test
    void readsFolderRootsNestedFoldersPrefixesAndMultiGeometry() throws IOException {
        File file = write("""
                <?xml version="1.0" encoding="UTF-8"?>
                <kml:kml xmlns:kml="http://www.opengis.net/kml/2.2" xmlns:gx="http://www.google.com/kml/ext/2.2">
                <kml:Folder>
                    <kml:name>root</kml:name>
                    <kml:Style id="default"/>
                    <kml:Folder>
                        <kml:Placemark>
                            <kml:name>first</kml:name>
                            <kml:description></kml:description>
                            %s
                        </kml:Placemark>
                        <kml:Placemark>
                            <kml:name>point</kml:name>
                            <kml:Point><kml:coordinates>127,37,0</kml:coordinates></kml:Point>
                        </kml:Placemark>
                    </kml:Folder>
                    <kml:Placemark>
                        <kml:name>second</kml:name>
                        <kml:MultiGeometry>
                            <kml:Model>
                                <gx:altitudeMode>relativeToSeaFloor</gx:altitudeMode>
                                <kml:Location><kml:longitude>126</kml:longitude><kml:latitude>36</kml:latitude></kml:Location>
                                <kml:Link><kml:href>b.glb</kml:href></kml:Link>
                            </kml:Model>
                        </kml:MultiGeometry>
                    </kml:Placemark>
                </kml:Folder>
                </kml:kml>""".formatted(MODEL.replace("<", "<kml:").replace("<kml:/", "</kml:")));
        List<TileTransformInfo> all = new KmlReader().readAll(file);
        assertEquals(2, all.size());

        TileTransformInfo first = all.get(0);
        assertEquals("first", first.getName());
        assertEquals(12.5, first.getPosition().z, 1e-12);
        assertEquals("relativeToGround", first.getAltitudeMode());
        assertEquals(90, first.getHeading());
        assertEquals(10, first.getTilt());
        assertEquals(-5, first.getRoll());
        assertEquals(2, first.getScaleX());
        assertEquals(3, first.getScaleY());
        assertEquals(4, first.getScaleZ());
        assertEquals("models/house.dae", first.getHref());

        TileTransformInfo second = all.get(1);
        assertEquals("second", second.getName());
        assertEquals("relativeToSeaFloor", second.getAltitudeMode());
        assertEquals("b.glb", second.getHref());
    }

    @Test
    void usesTheKmlDefaultsAndSkipsModelsWithoutALocation() throws IOException {
        File file = write("""
                <kml xmlns="http://www.opengis.net/kml/2.2">
                <Placemark>
                    <name>defaults</name>
                    <Model>
                        <Location><longitude>127</longitude><latitude>37</latitude></Location>
                        <Link><href>a.dae</href></Link>
                    </Model>
                    <Model>
                        <Link><href>no-location.dae</href></Link>
                    </Model>
                </Placemark>
                <Placemark>
                    <name>scale outside of Scale</name>
                    <Model>
                        <Location><longitude>127</longitude><latitude>37</latitude></Location>
                        <Scale><x>-1</x></Scale>
                        <ResourceMap><Alias><targetHref>x</targetHref><sourceHref>y</sourceHref></Alias></ResourceMap>
                    </Model>
                </Placemark>
                </kml>""");
        List<TileTransformInfo> all = new KmlReader().readAll(file);
        assertEquals(2, all.size());
        TileTransformInfo info = all.get(0);
        assertEquals("clampToGround", info.getAltitudeMode());
        assertEquals(0, info.getPosition().z);
        assertEquals(0, info.getHeading());
        assertEquals(1, info.getScaleX());
        assertEquals(1, info.getScaleY());
        assertEquals(1, info.getScaleZ());
        // a non-positive scale falls back to 1
        assertEquals(1, all.get(1).getScaleX());
        assertNull(all.get(1).getHref());
    }

    @Test
    void streamsTheSamePlacementsAsReadAll() throws IOException {
        File file = write("<kml><Document>" + ("<Placemark><name>p</name>" + MODEL + "</Placemark>").repeat(5) + "</Document></kml>");
        List<TileTransformInfo> streamed = new ArrayList<>();
        new KmlReader().readEach(file, streamed::add);
        assertEquals(5, streamed.size());
        assertEquals(new KmlReader().readAll(file).size(), streamed.size());
        assertEquals("models/house.dae", new KmlReader().read(file).getHref());
    }

    @Test
    void rejectsExternalEntities() throws IOException {
        File secret = write("secret");
        File file = write("""
                <?xml version="1.0"?>
                <!DOCTYPE kml [<!ENTITY xxe SYSTEM "%s">]>
                <kml><Placemark><name>&xxe;</name>%s</Placemark></kml>""".formatted(secret.toURI(), MODEL));
        assertThrows(RuntimeException.class, () -> new KmlReader().readAll(file));
    }
}
