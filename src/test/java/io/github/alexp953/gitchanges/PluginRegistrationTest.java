package io.github.alexp953.gitchanges;

import org.junit.Test;
import org.w3c.dom.Element;

import javax.xml.parsers.DocumentBuilderFactory;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

public class PluginRegistrationTest {
    @Test
    public void registersGitToolWindow() throws Exception {
        try (var descriptor = getClass().getResourceAsStream("/META-INF/plugin.xml")) {
            assertNotNull(descriptor);
            var document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(descriptor);
            var window = (Element) document.getElementsByTagName("toolWindow").item(0);
            assertNotNull(window);
            assertEquals("Cambios de Git", window.getAttribute("id"));
            Class.forName(window.getAttribute("factoryClass"));
        }
    }
}
