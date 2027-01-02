# DefaultApi

All URIs are relative to *http://localhost*

| Method | HTTP request | Description |
|------------- | ------------- | -------------|
| [**getGallery**](DefaultApi.md#getGallery) | **GET** /gallery | List albums of different kinds |
| [**getGalleryWithHttpInfo**](DefaultApi.md#getGalleryWithHttpInfo) | **GET** /gallery | List albums of different kinds |
| [**saveAlbum**](DefaultApi.md#saveAlbum) | **POST** /albums | Save an album of any kind |
| [**saveAlbumWithHttpInfo**](DefaultApi.md#saveAlbumWithHttpInfo) | **POST** /albums | Save an album of any kind |



## getGallery

> Gallery getGallery()

List albums of different kinds

### Example

```java
// Import classes:
import org.openapitools.client.ApiClient;
import org.openapitools.client.ApiException;
import org.openapitools.client.Configuration;
import org.openapitools.client.model.Album;
import org.openapitools.client.model.Gallery;
import java.util.*;
import org.openapitools.client.api.DefaultApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("http://localhost");

        DefaultApi apiInstance = new DefaultApi(defaultClient);
        try {
            Gallery result = apiInstance.getGallery();
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling DefaultApi#getGallery");
            System.err.println("Status code: " + e.getCode());
            System.err.println("Reason: " + e.getResponseBody());
            System.err.println("Response headers: " + e.getResponseHeaders());
            e.printStackTrace();
        }
    }
}
```

### Parameters

This endpoint does not need any parameter.

### Return type

[**Gallery**](Gallery.md)


### Authorization

No authorization required

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The gallery |  -  |

## getGalleryWithHttpInfo

> ApiResponse<Gallery> getGalleryWithHttpInfo()

List albums of different kinds

### Example

```java
// Import classes:
import org.openapitools.client.ApiClient;
import org.openapitools.client.ApiException;
import org.openapitools.client.ApiResponse;
import org.openapitools.client.Configuration;
import org.openapitools.client.model.Album;
import org.openapitools.client.model.Gallery;
import java.util.*;
import org.openapitools.client.api.DefaultApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("http://localhost");

        DefaultApi apiInstance = new DefaultApi(defaultClient);
        try {
            ApiResponse<Gallery> response = apiInstance.getGalleryWithHttpInfo();
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling DefaultApi#getGallery");
            System.err.println("Status code: " + e.getCode());
            System.err.println("Response headers: " + e.getResponseHeaders());
            System.err.println("Reason: " + e.getResponseBody());
            e.printStackTrace();
        }
    }
}
```

### Parameters

This endpoint does not need any parameter.

### Return type

ApiResponse<[**Gallery**](Gallery.md)>


### Authorization

No authorization required

### HTTP request headers

- **Content-Type**: Not defined
- **Accept**: application/json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The gallery |  -  |


## saveAlbum

> Album<? extends org.openapitools.client.model.MediaItem, ?, ?, ?> saveAlbum(album)

Save an album of any kind

### Example

```java
// Import classes:
import org.openapitools.client.ApiClient;
import org.openapitools.client.ApiException;
import org.openapitools.client.Configuration;
import org.openapitools.client.model.Album;
import org.openapitools.client.model.Gallery;
import java.util.*;
import org.openapitools.client.api.DefaultApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("http://localhost");

        DefaultApi apiInstance = new DefaultApi(defaultClient);
        Album<? extends org.openapitools.client.model.MediaItem, ?, ?, ?> album = new Album(); // Album<? extends org.openapitools.client.model.MediaItem, ?, ?, ?> | 
        try {
            Album<? extends org.openapitools.client.model.MediaItem, ?, ?, ?> result = apiInstance.saveAlbum(album);
            System.out.println(result);
        } catch (ApiException e) {
            System.err.println("Exception when calling DefaultApi#saveAlbum");
            System.err.println("Status code: " + e.getCode());
            System.err.println("Reason: " + e.getResponseBody());
            System.err.println("Response headers: " + e.getResponseHeaders());
            e.printStackTrace();
        }
    }
}
```

### Parameters


| Name | Type | Description  | Notes |
|------------- | ------------- | ------------- | -------------|
| **album** | [**Album&lt;? extends org.openapitools.client.model.MediaItem, ?, ?, ?&gt;**](Album.md)|  | |

### Return type

[**Album&lt;? extends org.openapitools.client.model.MediaItem, ?, ?, ?&gt;**](Album.md)


### Authorization

No authorization required

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The saved album |  -  |

## saveAlbumWithHttpInfo

> ApiResponse<Album<? extends org.openapitools.client.model.MediaItem, ?, ?, ?>> saveAlbumWithHttpInfo(album)

Save an album of any kind

### Example

```java
// Import classes:
import org.openapitools.client.ApiClient;
import org.openapitools.client.ApiException;
import org.openapitools.client.ApiResponse;
import org.openapitools.client.Configuration;
import org.openapitools.client.model.Album;
import org.openapitools.client.model.Gallery;
import java.util.*;
import org.openapitools.client.api.DefaultApi;

public class Example {
    public static void main(String[] args) {
        ApiClient defaultClient = Configuration.getDefaultApiClient();
        defaultClient.setBasePath("http://localhost");

        DefaultApi apiInstance = new DefaultApi(defaultClient);
        Album<? extends org.openapitools.client.model.MediaItem, ?, ?, ?> album = new Album(); // Album<? extends org.openapitools.client.model.MediaItem, ?, ?, ?> | 
        try {
            ApiResponse<Album<? extends org.openapitools.client.model.MediaItem, ?, ?, ?>> response = apiInstance.saveAlbumWithHttpInfo(album);
            System.out.println("Status code: " + response.getStatusCode());
            System.out.println("Response headers: " + response.getHeaders());
            System.out.println("Response body: " + response.getData());
        } catch (ApiException e) {
            System.err.println("Exception when calling DefaultApi#saveAlbum");
            System.err.println("Status code: " + e.getCode());
            System.err.println("Response headers: " + e.getResponseHeaders());
            System.err.println("Reason: " + e.getResponseBody());
            e.printStackTrace();
        }
    }
}
```

### Parameters


| Name | Type | Description  | Notes |
|------------- | ------------- | ------------- | -------------|
| **album** | [**Album&lt;? extends org.openapitools.client.model.MediaItem, ?, ?, ?&gt;**](Album.md)|  | |

### Return type

ApiResponse<[**Album&lt;? extends org.openapitools.client.model.MediaItem, ?, ?, ?&gt;**](Album.md)>


### Authorization

No authorization required

### HTTP request headers

- **Content-Type**: application/json
- **Accept**: application/json

### HTTP response details
| Status code | Description | Response headers |
|-------------|-------------|------------------|
| **200** | The saved album |  -  |

