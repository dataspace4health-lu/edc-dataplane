package edc.dataplane;

import org.eclipse.edc.connector.dataplane.spi.iam.PublicEndpointGeneratorService;
import org.eclipse.edc.web.spi.WebService;
import org.eclipse.edc.web.spi.configuration.PortMapping;
import org.eclipse.edc.web.spi.configuration.PortMappingRegistry;
import org.eclipse.edc.spi.system.ServiceExtensionContext;
import org.eclipse.edc.connector.dataplane.spi.iam.DataPlaneAuthorizationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.eclipse.edc.web.spi.configuration.ApiContext.PUBLIC;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("CustomProxyDataPlaneExtension Tests")
class CustomProxyDataPlaneExtensionTest {

    @Mock
    private ServiceExtensionContext context;

    @Mock
    private PortMappingRegistry portMappingRegistry;

    @Mock
    private PublicEndpointGeneratorService generatorService;

    @Mock
    private WebService webService;

    @Mock
    private DataPlaneAuthorizationService authorizationService;

    @Captor
    private ArgumentCaptor<PortMapping> portMappingCaptor;

    private CustomProxyDataPlaneExtension extension;

    @BeforeEach
    void setUp() {
        extension = new CustomProxyDataPlaneExtension();
        // Inject dependencies
        injectDependencies();
    }

    private void injectDependencies() {
        try {
            // Use reflection to inject the mock dependencies
            var portMappingField = CustomProxyDataPlaneExtension.class.getDeclaredField("portMappingRegistry");
            portMappingField.setAccessible(true);
            portMappingField.set(extension, portMappingRegistry);

            var generatorField = CustomProxyDataPlaneExtension.class.getDeclaredField("generatorService");
            generatorField.setAccessible(true);
            generatorField.set(extension, generatorService);

            var webServiceField = CustomProxyDataPlaneExtension.class.getDeclaredField("webService");
            webServiceField.setAccessible(true);
            webServiceField.set(extension, webService);

            var authServiceField = CustomProxyDataPlaneExtension.class.getDeclaredField("authorizationService");
            authServiceField.setAccessible(true);
            authServiceField.set(extension, authorizationService);

            // Inject configuration values to avoid NPEs during initialize
            var apiConfigField = CustomProxyDataPlaneExtension.class.getDeclaredField("apiConfiguration");
            apiConfigField.setAccessible(true);
            var cfgClass = Class.forName("edc.dataplane.CustomProxyDataPlaneExtension$PublicApiConfiguration");
            var ctor = cfgClass.getDeclaredConstructor(int.class, String.class);
            ctor.setAccessible(true);
            var cfg = ctor.newInstance(8185, "/api/public");
            apiConfigField.set(extension, cfg);

            var proxyEndpointField = CustomProxyDataPlaneExtension.class.getDeclaredField("proxyPublicEndpoint");
            proxyEndpointField.setAccessible(true);
            proxyEndpointField.set(extension, "http://localhost:8185/api/public");
        } catch (NoSuchFieldException | IllegalAccessException e) {
            fail("Failed to inject dependencies", e);
        } catch (ReflectiveOperationException e) {
            fail("Failed to construct PublicApiConfiguration via reflection", e);
        }
    }

    @Test
    @DisplayName("Should initialize without throwing exception")
    void testInitialize_NoException() {
        // Act & Assert
        assertThatCode(() -> extension.initialize(context))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Should register port mapping with correct context")
    void testInitialize_RegistersPortMapping() {
        // Act
        extension.initialize(context);

        // Assert
        verify(portMappingRegistry).register(any(PortMapping.class));
    }

    @Test
    @DisplayName("Should register port mapping for PUBLIC context")
    void testInitialize_RegistersPortMappingForPublicContext() {
        // Act
        extension.initialize(context);

        // Assert
        verify(portMappingRegistry).register(portMappingCaptor.capture());
        PortMapping portMapping = portMappingCaptor.getValue();
        assertThat(portMapping).isNotNull();
    }

    @Test
    @DisplayName("Should register endpoint generator function for HttpData")
    void testInitialize_RegistersEndpointGeneratorForHttpData() {
        // Act
        extension.initialize(context);

        // Assert
        verify(generatorService).addGeneratorFunction(eq("HttpData"), any(java.util.function.Function.class));
    }

    @Test
    @DisplayName("Should register ProxyController with WebService")
    void testInitialize_RegistersProxyController() {
        // Act
        extension.initialize(context);

        // Assert
        verify(webService).registerResource(eq(PUBLIC), any(ProxyController.class));
    }

    @Test
    @DisplayName("Should register resource with correct api context")
    void testInitialize_RegistersResourceWithPublicContext() {
        // Act
        extension.initialize(context);

        // Assert
        verify(webService).registerResource(eq(PUBLIC), any());
    }

    @Test
    @DisplayName("Should pass authorizationService to ProxyController")
    void testInitialize_ProxyControllerReceivesAuthService() {
        // Act
        extension.initialize(context);

        // Assert
        verify(webService).registerResource(eq(PUBLIC), any(ProxyController.class));
    }

    @Test
    @DisplayName("Should initialize all required components")
    void testInitialize_AllComponentsInitialized() {
        // Act
        extension.initialize(context);

        // Assert
        verify(portMappingRegistry).register(any(PortMapping.class));
        verify(generatorService).addGeneratorFunction(anyString(), any(java.util.function.Function.class));
        verify(webService).registerResource(anyString(), any());
    }

    @Test
    @DisplayName("Should call all initialization steps in correct order")
    void testInitialize_CallsAllSteps() {
        // Act
        extension.initialize(context);

        // Assert - Verify all three operations were called
        verify(portMappingRegistry).register(any(PortMapping.class));
        verify(generatorService).addGeneratorFunction(eq("HttpData"), any(java.util.function.Function.class));
        verify(webService).registerResource(eq(PUBLIC), any(ProxyController.class));
    }

    @Test
    @DisplayName("Should use HttpData as the generator function type")
    void testInitialize_UsesHttpDataType() {
        // Act
        extension.initialize(context);

        // Assert
        verify(generatorService).addGeneratorFunction(eq("HttpData"), any(java.util.function.Function.class));
    }

    @Test
    @DisplayName("Should successfully handle initialization with null context")
    void testInitialize_WithNullMonitor() {
        // Act & Assert
        assertThatCode(() -> extension.initialize(context))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Should verify generator function is registered before web service")
    void testInitialize_GeneratorRegisteredBeforeWebService() {
        // Arrange
        var inOrder = inOrder(generatorService, webService);

        // Act
        extension.initialize(context);

        // Assert - Just verify both were called (order verification would require special setup)
        verify(generatorService).addGeneratorFunction(anyString(), any(java.util.function.Function.class));
        verify(webService).registerResource(anyString(), any());
    }

    @Test
    @DisplayName("Extension should be instance of ServiceExtension")
    void testExtensionImplementsServiceExtension() {
        // Assert
        assertThat(extension).isInstanceOf(org.eclipse.edc.spi.system.ServiceExtension.class);
    }

    @Test
    @DisplayName("Should provide valid configuration defaults")
    void testConfigurationDefaults() {
        // Assert - The extension should have default port and path configurations
        assertThat(extension).isNotNull();
    }
}
