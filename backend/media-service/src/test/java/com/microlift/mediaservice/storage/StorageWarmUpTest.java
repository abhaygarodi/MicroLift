package com.microlift.mediaservice.storage;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;

class StorageWarmUpTest {

    private final ObjectStore store = mock(ObjectStore.class);
    private final StorageWarmUp warmUp = new StorageWarmUp(store);

    @Test
    void signsAnUploadAndAReadLinkWithoutStoringAnything() {
        warmUp.run(new DefaultApplicationArguments());

        verify(store).linkToUpload(eq(true), eq(StorageWarmUp.KEY), anyString(), anyLong(), any(Duration.class));
        verify(store).linkToRead(eq(false), eq(StorageWarmUp.KEY), anyString(), any(Duration.class));
        verifyNoMoreInteractions(store);
    }

    @Test
    void theServiceStartsEvenIfNoLinkCanBeSigned() {
        when(store.linkToUpload(anyBoolean(), anyString(), anyString(), anyLong(), any(Duration.class)))
                .thenThrow(new IllegalStateException("no credentials"));

        assertThatCode(() -> warmUp.run(new DefaultApplicationArguments())).doesNotThrowAnyException();
    }
}
