import java.nio.file.*;
import java.util.*;
import javax.xml.parsers.*;
import org.w3c.dom.*;

/** Converts the project's path/group/linear-gradient SVG subset, not a general SVG engine. */
public final class VectorAsset {
    static final Map<String, Element> gradients = new HashMap<>();
    static final StringBuilder xml = new StringBuilder();
    static void paths(Element node, String inherited) {
        for (String attribute : new String[] {"transform", "style", "opacity", "fill-opacity", "stroke"})
            if (node.hasAttribute(attribute))
                throw new IllegalArgumentException("Unsupported SVG attribute " + attribute);
        String fill = node.hasAttribute("fill") ? node.getAttribute("fill") : inherited;
        if (node.getTagName().equals("path")) {
            xml.append("<path android:pathData=\"").append(node.getAttribute("d")).append("\"");
            if (fill.startsWith("url(#")) {
                Element g = gradients.get(fill.substring(5, fill.length() - 1));
                if (g == null)
                    throw new IllegalArgumentException("Missing gradient");
                xml.append("><aapt:attr name=\"android:fillColor\"><gradient android:type=\"linear\"");
                String[] attrs = {"x1", "y1", "x2", "y2"}, dest = {"startX", "startY", "endX", "endY"};
                for (int i = 0; i < 4; i++)
                    xml.append(" android:")
                        .append(dest[i])
                        .append("=\"")
                        .append(g.getAttribute(attrs[i]))
                        .append("\"");
                xml.append(">");
                NodeList stops = g.getElementsByTagName("stop");
                for (int i = 0; i < stops.getLength(); i++) {
                    Element s = (Element) stops.item(i);
                    xml.append("<item android:color=\"")
                        .append(s.getAttribute("stop-color"))
                        .append("\" android:offset=\"")
                        .append(s.hasAttribute("offset") ? s.getAttribute("offset") : "0")
                        .append("\"/>");
                }
                xml.append("</gradient></aapt:attr></path>");
            } else
                xml.append(" android:fillColor=\"").append(fill).append("\"/>");
        } else if (node.getTagName().equals("g") || node.getTagName().equals("svg")) {
            NodeList children = node.getChildNodes();
            for (int i = 0; i < children.getLength(); i++)
                if (children.item(i) instanceof Element)
                    paths((Element) children.item(i), fill);
        } else if (!Arrays.asList("defs", "title", "desc").contains(node.getTagName()))
            throw new IllegalArgumentException("Unsupported SVG element " + node.getTagName());
    }
    public static void main(String[] args) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        Element svg = f.newDocumentBuilder().parse(args[0]).getDocumentElement();
        String[] box = svg.getAttribute("viewBox").split("\\s+");
        if (box.length != 4 || Double.parseDouble(box[0]) != 0 || Double.parseDouble(box[1]) != 0)
            throw new IllegalArgumentException("SVG viewBox must start at zero");
        NodeList gs = svg.getElementsByTagName("linearGradient");
        for (int i = 0; i < gs.getLength(); i++) {
            Element g = (Element) gs.item(i);
            gradients.put(g.getAttribute("id"), g);
        }
        xml.append("<vector xmlns:android=\"http://schemas.android.com/apk/res/android\" "
                   + "xmlns:aapt=\"http://schemas.android.com/aapt\" android:width=\"")
            .append(box[2])
            .append("dp\" android:height=\"")
            .append(box[3])
            .append("dp\" android:viewportWidth=\"")
            .append(box[2])
            .append("\" android:viewportHeight=\"")
            .append(box[3])
            .append("\">");
        paths(svg, "#000000");
        xml.append("</vector>");
        Path out = Paths.get(args[1]);
        Files.createDirectories(out.getParent());
        Files.write(out, xml.toString().getBytes("UTF-8"));
    }
}
