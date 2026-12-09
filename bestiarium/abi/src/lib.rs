//! How a host (a browser, a JVM) talks to a Bestiarium WebAssembly module: one JSON request in,
//! one JSON answer out. Three exported functions move the bytes, so no binding generator is
//! needed and every host uses the same few lines.

/// Exports `alloc`, `dealloc` and `call` from the module. `$answer` is a `fn(&str) -> String`
/// that takes the request and gives the answer.
#[macro_export]
macro_rules! export_json_call {
    ($answer:path) => {
        /// Memory for a request. The host writes the JSON there and passes it to [`call`].
        #[unsafe(no_mangle)]
        pub extern "C" fn alloc(len: usize) -> *mut u8 {
            Box::leak(vec![0u8; len].into_boxed_slice()).as_mut_ptr()
        }

        /// # Safety
        /// `ptr` and `len` must come from [`alloc`] or from the answer of [`call`], and are
        /// used once.
        #[unsafe(no_mangle)]
        pub unsafe extern "C" fn dealloc(ptr: *mut u8, len: usize) {
            drop(unsafe { Box::from_raw(std::ptr::slice_from_raw_parts_mut(ptr, len)) });
        }

        /// Answers the request at `ptr`. The answer's address is in the high half of the result
        /// and its length in the low half. The host frees both buffers with [`dealloc`].
        ///
        /// # Safety
        /// `ptr` and `len` must describe a buffer from [`alloc`] that holds UTF-8.
        #[unsafe(no_mangle)]
        pub unsafe extern "C" fn call(ptr: *const u8, len: usize) -> u64 {
            let request = unsafe { std::slice::from_raw_parts(ptr, len) };
            let answer: String = $answer(&String::from_utf8_lossy(request));
            let answer = Box::leak(answer.into_bytes().into_boxed_slice());
            ((answer.as_mut_ptr() as u64) << 32) | answer.len() as u64
        }
    };
}
